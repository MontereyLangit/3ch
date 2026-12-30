package io._3ch.bbs.service.posting

import cats.data.Kleisli
import io._3ch.bbs.model.entity.{Board, Post, PosterLog, PostReservation, RecentPost, RecentPoster, Thread, ThreadState}
import io._3ch.bbs.model.posting.{ThreadPosting, ThreadPostingKind, ThreadWriteResult}
import io._3ch.bbs.model.posting.moderation.{PostRateCheck, PostRateFinding, PostRateFlow, PostRateLimit, ThreadCreationRejection}
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey}
import io._3ch.common.model.posting.ThreadWriteRejection

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Success, Try}
import scala.util.control.NonFatal

/**
  * スレッド書込サービス
  *
  * スレ立て規制と連投規制を判定してからレスを追記し、一覧と直近書き込みに反映する
  * 同時の投稿は、板単位では投稿枠、スレ単位では最後のレス番号を条件にした追記で見落とさない
  */
object ThreadWriteService {

  /** 時刻によらず残す直近書き込みの件数 */
  private val RecentPostsKept = 500

  /** スレ立ての一覧への登録を試みる回数 */
  private val InsertAttempts = 3

  /**
    * 依存関係
    *
    * @param reservePost 板の投稿枠の確保
    * @param releasePost 板の投稿枠の解放
    * @param findPosters 板の直近の書き込みの投稿者の取得
    * @param findThreadCreators 板の直近のスレ立ての投稿者の取得
    * @param findPosterLogs アカウントまたはIPが同じ投稿者情報の取得
    * @param findPosts レス番号順のレスの取得
    * @param insertBoard 板の追加（既にあれば何もしない）
    * @param appendPost レスと投稿者情報の追記（条件の状態と違えば追記せず、追記前の状態を返す）
    * @param insertThread スレッドの追加
    * @param updatePosted 書き込みの一覧への反映
    * @param findThread スレッドの取得
    * @param updateList 板のスレッド一覧のキャッシュへの反映
    * @param insertRecentPost 直近書き込みの追加
    * @param deleteOldRecentPosts 保持対象から外れた直近書き込みの削除
    */
  final case class Dependencies(
      reservePost: (BoardId, RecentPoster) => Future[PostReservation],
      releasePost: (BoardId, PostReservation) => Future[Unit],
      findPosters: (BoardId, Long, Int) => Future[Vector[RecentPoster]],
      findThreadCreators: (BoardId, Long, Int) => Future[Vector[RecentPoster]],
      findPosterLogs: (BoardId, ThreadKey, Option[String], Option[String]) => Future[Vector[PosterLog]],
      findPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      insertBoard: Board => Future[Boolean],
      appendPost: (BoardId, ThreadKey, Post, PosterLog, ThreadState) => Future[Either[ThreadState, Int]],
      insertThread: (Thread, BbsSettings) => Future[Boolean],
      updatePosted: (BoardId, ThreadKey, Int, Int, Int, Long) => Future[Boolean],
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      updateList: Thread => Future[Unit],
      insertRecentPost: RecentPost => Future[Unit],
      deleteOldRecentPosts: (Long, Int) => Future[Int]
  )

  /**
    * レスを書き込みます
    *
    * 規制とスレッドの状態による拒否は戻り値で表す
    * 直近書き込みの記録に失敗しても、確定した書き込みは成功にする
    *
    * @param deps 依存関係
    * @return 書き込む内容から書き込みの結果へのKleisli射
    */
  def write(deps: Dependencies): Kleisli[Future, ThreadPosting, ThreadWriteResult] = Kleisli { posting =>
    reserve(deps, posting).flatMap { reservation =>
      creationRejection(deps, posting, reservation).flatMap {
        case Some(rejection) => Future.successful(ThreadWriteResult.CreationLimited(rejection))
        case None            => writeAfter(deps, posting, findBoardHistory(deps, posting, reservation))(postsOf(posting))
      }.transformWith(settle(deps, posting, reservation, _))
    }
  }

  /**
    * 板の投稿枠を確保します
    *
    * 規制で拒否しない投稿では、確保に失敗しても書き込みを止めない
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @return 投稿枠（確保に失敗したまま続ける場合はNone）
    */
  private def reserve(deps: Dependencies, posting: ThreadPosting): Future[Option[PostReservation]] = {
    val limited = posting.kind match {
      case ThreadPostingKind.Create(_, limit) => limit.isDefined
      case ThreadPostingKind.Reply(_)         => false
    }
    val reserved = deps.reservePost(posting.boardId, posting.poster).map(Option(_))
    if (limited || posting.rateLimit.exists(_.enforce)) reserved else reserved.recover { case NonFatal(_) => None }
  }

  /**
    * 書き込みを記録し、投稿枠を解放します
    *
    * 記録に失敗した場合は、判定から漏れないように投稿枠を残す
    * 記録と解放の失敗は、書き込みの結果に影響させない
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param reservation 投稿枠
    * @param result 書き込みの結果
    * @return 書き込みの結果
    */
  private def settle(
      deps: Dependencies,
      posting: ThreadPosting,
      reservation: Option[PostReservation],
      result: Try[ThreadWriteResult]
  ): Future[ThreadWriteResult] = {
    def release(): Future[Unit] = reservation.fold(Future.unit)(deps.releasePost(posting.boardId, _))
    val settled = result match {
      case Success(ThreadWriteResult.Written(number, _)) =>
        for {
          _ <- deps.insertRecentPost(posting.recentPost(number))
          _ <- release()
          _ <- deps.deleteOldRecentPosts(posting.post.createdAt, RecentPostsKept)
        } yield ()
      case _ => release()
    }
    settled.recover { case NonFatal(_) => () }.flatMap(_ => Future.fromTry(result))
  }

  private def creationRejection(
      deps: Dependencies,
      posting: ThreadPosting,
      reservation: Option[PostReservation]
  ): Future[Option[ThreadCreationRejection]] =
    posting.kind match {
      case ThreadPostingKind.Create(_, Some(limit)) =>
        val since = posting.post.createdAt - (limit.windowSeconds * 1000).toLong
        deps.findThreadCreators(posting.boardId, since, PostRateLimit.HistoryLimit).map { creators =>
          limit.check(reservation.fold(creators)(_.creations.history(creators)), posting.post.createdAt / 1000.0)
        }
      case _ => Future.successful(None)
    }

  private def findBoardHistory(
      deps: Dependencies,
      posting: ThreadPosting,
      reservation: Option[PostReservation]
  ): Future[Vector[RecentPoster]] = posting.rateLimit.fold(Future.successful(Vector.empty)) { check =>
    val dayAgo = posting.post.createdAt - (PostRateLimit.DaySeconds * 1000).toLong
    readable(check, deps.findPosters(posting.boardId, dayAgo, PostRateLimit.HistoryLimit))
      .map(posters => reservation.fold(posters)(_.history(posters)))
  }

  private def postsOf(posting: ThreadPosting): Vector[Post] = posting.kind match {
    case ThreadPostingKind.Create(_, _)  => Vector.empty
    case ThreadPostingKind.Reply(thread) => thread.posts
  }

  private def isCreating(posting: ThreadPosting): Boolean = posting.kind match {
    case ThreadPostingKind.Create(_, _) => true
    case ThreadPostingKind.Reply(_)     => false
  }

  /**
    * 連投規制を判定し、判定に使ったレスの直後に書き込みます
    *
    * 判定の後に他のレスが付いていれば、読み直して判定からやり直す
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param board 板の履歴の取得結果
    * @param posts 判定に使うレス
    * @return 書き込みの結果
    */
  private def writeAfter(deps: Dependencies, posting: ThreadPosting, board: Future[Vector[RecentPoster]])(
      posts: Vector[Post]
  ): Future[ThreadWriteResult] = {
    val last = posts.lastOption.fold(0)(_.resNo)
    if (last >= ThreadState.MaxResNo) Future.successful(ThreadWriteResult.Full)
    else judge(deps, posting, board, posts).flatMap {
      case PostRateFlow.Verdict.Refuse(rejection) => Future.successful(ThreadWriteResult.RateLimited(rejection))
      case PostRateFlow.Verdict.Swallow           => Future.successful(ThreadWriteResult.Swallowed(last + 1))
      case PostRateFlow.Verdict.Store(observed)   =>
        append(deps, posting, last).flatMap {
          case Right(number) => list(deps, posting, number, observed)
          case Left(state)   => state.writeRejection(isCreating(posting)) match {
              case Some(ThreadWriteRejection.DuplicateKey) => resume(deps, posting, observed)
              case Some(rejection)                         => Future.successful(ThreadWriteResult.Refused(rejection))
              case None => deps.findPosts(posting.boardId, posting.threadKey).flatMap(writeAfter(deps, posting, board))
            }
        }
    }
  }

  private def judge(
      deps: Dependencies,
      posting: ThreadPosting,
      board: Future[Vector[RecentPoster]],
      posts: Vector[Post]
  ): Future[PostRateFlow.Verdict] =
    posting.rateLimit.fold(Future.successful(PostRateFlow.Verdict.Store(Nil))) { check =>
      val logs = if (posts.isEmpty) Future.successful(Vector.empty)
      else readable(check, deps.findPosterLogs(posting.boardId, posting.threadKey, posting.log.accountId, posting.log.ip))
      board.zip(logs).map { (posters, posterLogs) =>
        PostRateFlow.judge(
          check,
          PostRateLimit.threadHistory(posts, posterLogs, check.pass),
          PostRateLimit.boardHistory(posters, check.pass),
          PostRateLimit.copipe(posts, posting.post.message),
          posting.post.createdAt / 1000.0
        )
      }
    }

  /**
    * 判定に使う履歴を返します
    *
    * 試行モードでは、履歴の取得に失敗しても空として扱い、書き込みを止めない
    *
    * @param check 連投規制の判定に使う値と設定
    * @param history 履歴の取得結果
    * @return 履歴
    */
  private def readable[A](check: PostRateCheck, history: Future[Vector[A]]): Future[Vector[A]] =
    if (check.enforce) history else history.recover { case NonFatal(_) => Vector.empty }

  private def append(deps: Dependencies, posting: ThreadPosting, last: Int): Future[Either[ThreadState, Int]] = for {
    _ <- if (isCreating(posting)) deps.insertBoard(Board.initial(posting.boardId, posting.post.createdAt)) else Future.successful(false)
    appended <- deps.appendPost(posting.boardId, posting.threadKey, posting.post, posting.log, ThreadState.writable(last))
  } yield appended

  /**
    * >>1の保存後に一覧への登録が失敗したスレ立てを、登録から再開します
    *
    * 一覧に無く、保存済みの>>1が同じ書き込みの場合だけ再開し、それ以外はスレッドキーの重複として拒否する
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param observed 記録する判定
    * @return 書き込みの結果
    */
  private def resume(deps: Dependencies, posting: ThreadPosting, observed: Seq[PostRateFinding]): Future[ThreadWriteResult] = {
    val duplicated = Future.successful(ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey))
    deps.findThread(posting.boardId, posting.threadKey).flatMap {
      case Some(_) => duplicated
      case None    =>
        for {
          posts <- deps.findPosts(posting.boardId, posting.threadKey)
          logs <- deps.findPosterLogs(posting.boardId, posting.threadKey, posting.log.accountId, posting.log.ip)
          result <- (posts, logs) match {
            case (Vector(first), Vector(log)) if posting.isResubmissionOf(first, log) => list(deps, posting, first.resNo, observed)
            case _                                                                    => duplicated
          }
        } yield result
    }
  }

  /**
    * 確定した書き込みを一覧に反映します
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param number 確定したレス番号
    * @param observed 記録する判定
    * @return 書き込みの結果
    */
  private def list(
      deps: Dependencies,
      posting: ThreadPosting,
      number: Int,
      observed: Seq[PostRateFinding]
  ): Future[ThreadWriteResult] = {
    val written = ThreadWriteResult.Written(number, observed)
    val find = () => deps.findThread(posting.boardId, posting.threadKey)
    posting.kind match {
      case ThreadPostingKind.Create(settings, _) =>
        val created = posting.createdThread
        insertThread(deps, created, settings, InsertAttempts).flatMap { inserted =>
          // 応答を受け取れなかった登録が済んでいた場合は、登録済みのスレッドを使う
          if (inserted) Future.successful(Some(created))
          else find().map(_.filter(thread => thread.isListed && thread.subject == created.subject))
        }.flatMap(_.fold(Future.successful(ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey))) { thread =>
          deps.updateList(thread).map(_ => written)
        })
      case ThreadPostingKind.Reply(_) =>
        find().flatMap(_.fold(Future.unit) { thread =>
          val postedAt = if (posting.sage) thread.lastPostedAt else posting.post.createdAt
          for {
            _ <- deps.updatePosted(posting.boardId, posting.threadKey, number, thread.pv, thread.ccu, postedAt)
            updated <- find()
            _ <- updated.fold(Future.unit)(deps.updateList)
          } yield ()
        }).map(_ => written)
    }
  }

  /**
    * スレッドを一覧に登録します
    *
    * 送り直した投稿は別のスレッドキーになるので、失敗したらこの場で繰り返す
    *
    * @param deps 依存関係
    * @param thread スレッド
    * @param settings スレッド設定
    * @param attempts 残りの試行回数
    * @return 登録したか（登録済みならfalse）
    */
  private def insertThread(deps: Dependencies, thread: Thread, settings: BbsSettings, attempts: Int): Future[Boolean] =
    Future.delegate(deps.insertThread(thread, settings)).recoverWith {
      case NonFatal(_) if attempts > 1 => insertThread(deps, thread, settings, attempts - 1)
    }
}
