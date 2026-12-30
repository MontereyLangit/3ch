package io._3ch.bbs.service.posting

import cats.data.Kleisli
import io._3ch.bbs.model.entity.{Board, Post, PosterLog, RecentPost, RecentPoster, Thread}
import io._3ch.bbs.model.posting.{ThreadPosting, ThreadPostingKind, ThreadWriteResult}
import io._3ch.bbs.model.posting.moderation.{PostRateCheck, PostRateFinding, PostRateFlow, PostRateLimit, ThreadCreationRejection}
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey}
import io._3ch.common.model.posting.ThreadWriteRejection

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * スレッド書込サービス
  *
  * スレ立て規制と連投規制を判定してからレスを追記し、一覧と直近書き込みに反映する
  */
object ThreadWriteService {

  /** 時刻によらず残す直近書き込みの件数 */
  private val RecentPostsKept = 500

  /**
    * 依存関係
    *
    * @param findPosters 板の直近の書き込みの投稿者の取得
    * @param findThreadCreators 板の直近のスレ立ての投稿者の取得
    * @param findPosterLogs アカウントまたはIPが同じ投稿者情報の取得
    * @param insertBoard 板の追加（既にあれば何もしない）
    * @param appendPost レスと投稿者情報の追記
    * @param insertThread スレッドの追加
    * @param updatePosted 書き込みの一覧への反映
    * @param findThread スレッドの取得
    * @param updateList 板のスレッド一覧のキャッシュへの反映
    * @param insertRecentPost 直近書き込みの追加
    * @param deleteOldRecentPosts 保持対象から外れた直近書き込みの削除
    */
  final case class Dependencies(
      findPosters: (BoardId, Long, Int) => Future[Vector[RecentPoster]],
      findThreadCreators: (BoardId, Long, Int) => Future[Vector[RecentPoster]],
      findPosterLogs: (BoardId, ThreadKey, Option[String], Option[String]) => Future[Vector[PosterLog]],
      insertBoard: Board => Future[Boolean],
      appendPost: (BoardId, ThreadKey, Post, PosterLog, Boolean) => Future[Either[ThreadWriteRejection, Int]],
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
    creationRejection(deps, posting).flatMap {
      case Some(rejection) => Future.successful(ThreadWriteResult.CreationLimited(rejection))
      case None            => judge(deps, posting).flatMap {
          case PostRateFlow.Verdict.Refuse(rejection) => Future.successful(ThreadWriteResult.RateLimited(rejection))
          case PostRateFlow.Verdict.Swallow           => Future.successful(ThreadWriteResult.Swallowed(posting.post.resNo))
          case PostRateFlow.Verdict.Store(observed)   => store(deps, posting, observed)
        }
    }
  }

  private def creationRejection(deps: Dependencies, posting: ThreadPosting): Future[Option[ThreadCreationRejection]] =
    posting.kind match {
      case ThreadPostingKind.Create(_, Some(limit)) =>
        val since = posting.post.createdAt - (limit.windowSeconds * 1000).toLong
        deps.findThreadCreators(posting.boardId, since, PostRateLimit.HistoryLimit).map(limit.check(_, posting.post.createdAt / 1000.0))
      case _ => Future.successful(None)
    }

  private def judge(deps: Dependencies, posting: ThreadPosting): Future[PostRateFlow.Verdict] =
    posting.rateLimit.fold(Future.successful(PostRateFlow.Verdict.Store(Nil))) { check =>
      val posts = posting.kind match {
        case ThreadPostingKind.Create(_, _)  => Vector.empty
        case ThreadPostingKind.Reply(thread) => thread.posts
      }
      val dayAgo = posting.post.createdAt - (PostRateLimit.DaySeconds * 1000).toLong
      val board = readable(check, deps.findPosters(posting.boardId, dayAgo, PostRateLimit.HistoryLimit))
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

  private def store(deps: Dependencies, posting: ThreadPosting, observed: Seq[PostRateFinding]): Future[ThreadWriteResult] = {
    val creating = posting.kind match {
      case ThreadPostingKind.Create(_, _) => true
      case ThreadPostingKind.Reply(_)     => false
    }
    for {
      _ <- if (creating) deps.insertBoard(Board.initial(posting.boardId, posting.post.createdAt)) else Future.successful(false)
      appended <- deps.appendPost(posting.boardId, posting.threadKey, posting.post, posting.log, creating)
      result <- appended match {
        case Left(rejection) => Future.successful(ThreadWriteResult.Refused(rejection))
        case Right(number)   =>
          for {
            _ <- list(deps, posting, number)
            _ <- record(deps, posting, number)
          } yield ThreadWriteResult.Written(number, observed)
      }
    } yield result
  }

  private def list(deps: Dependencies, posting: ThreadPosting, number: Int): Future[Unit] = posting.kind match {
    case ThreadPostingKind.Create(settings, _) =>
      deps.insertThread(posting.createdThread, settings).flatMap(_ => deps.updateList(posting.createdThread))
    case ThreadPostingKind.Reply(_) =>
      val find = () => deps.findThread(posting.boardId, posting.threadKey)
      find().flatMap(_.fold(Future.unit) { thread =>
        val postedAt = if (posting.sage) thread.lastPostedAt else posting.post.createdAt
        for {
          _ <- deps.updatePosted(posting.boardId, posting.threadKey, number, thread.pv, thread.ccu, postedAt)
          updated <- find()
          _ <- updated.fold(Future.unit)(deps.updateList)
        } yield ()
      })
  }

  private def record(deps: Dependencies, posting: ThreadPosting, number: Int): Future[Unit] = (for {
    _ <- deps.insertRecentPost(posting.recentPost(number))
    _ <- deps.deleteOldRecentPosts(posting.post.createdAt, RecentPostsKept)
  } yield ()).recover { case NonFatal(_) => () }
}
