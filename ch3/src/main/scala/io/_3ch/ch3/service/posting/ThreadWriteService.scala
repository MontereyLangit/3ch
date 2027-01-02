package io._3ch.ch3.service.posting

import cats.data.Kleisli
import io._3ch.ch3.model.entity.{
  Board, Post, PostAppend, PosterLog, PostReservation, RecentPost, RecentPoster, RegulationRecord, Thread, ThreadState, ThreadStatus
}
import io._3ch.ch3.model.posting.{ThreadPosting, ThreadPostingKind, ThreadWriteResult}
import io._3ch.ch3.model.posting.moderation.{
  PosterGroup, PostRateCheck, PostRateFinding, PostRateFlow, PostRateHistory, PostRateLimit, PostRateRejection, ThreadCreationHistory,
  ThreadCreationLimit, ThreadCreationRejection
}
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection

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
    * @param listPosters 全板の直近の書き込みの投稿者の取得
    * @param findLastCopy 同じ本文の最後の書き込み時刻の取得（畳み込んだ本文のMD5、畳み込みレベル、現在時刻）
    * @param listThreadCreators 板の直近のスレ立ての投稿者の取得
    * @param existsSubject 指定したスレッドキーより後に立った同名のスレッドの有無
    * @param findLatestKey 指定したスレッドキー以前で、板で最後に立ったスレッドのキーの取得
    * @param listTatesugi 板のスレ立て履歴の取得
    * @param addTatesugi 板のスレ立て履歴の追加
    * @param listRateRecords SMB48の別リストの取得
    * @param addRateRecord SMB48の別リストへの追加と、期限が切れた記録の削除
    * @param listPosterLogs アカウントまたはIPが同じ投稿者情報の取得
    * @param listPosts レス番号順のレスの取得
    * @param insertBoard 板の追加（既にあれば何もしない）
    * @param appendPost レスと投稿者情報の追記（条件の状態と違うか、連合から届いた同じ投稿が保存済みなら追記しない）
    * @param insertThread スレッドの追加
    * @param updatePosted 書き込みの一覧への反映
    * @param findThread スレッドの取得
    * @param updateList 板のスレッド一覧のキャッシュへの反映
    * @param advanceBoard 板の最終投稿時刻の更新（応答を待たせずに裏で行う）
    * @param insertRecentPost 直近書き込みの追加
    * @param deleteOldRecentPosts 保持対象から外れた直近書き込みの削除
    */
  final case class Dependencies(
      reservePost: (BoardId, RecentPoster) => Future[PostReservation],
      releasePost: (BoardId, PostReservation) => Future[Unit],
      listPosters: (Long, Int) => Future[Vector[RecentPoster]],
      findLastCopy: (String, Int, Long) => Future[Option[Long]],
      listThreadCreators: (BoardId, Long, Int) => Future[Vector[RecentPoster]],
      existsSubject: (BoardId, ThreadTitle, ThreadKey) => Future[Boolean],
      findLatestKey: (BoardId, ThreadKey) => Future[Option[ThreadKey]],
      listTatesugi: (BoardId, Int) => Future[Vector[RegulationRecord]],
      addTatesugi: (BoardId, RegulationRecord) => Future[Unit],
      listRateRecords: (BoardId, Long) => Future[Vector[RegulationRecord]],
      addRateRecord: (BoardId, RegulationRecord, Long) => Future[Unit],
      listPosterLogs: (BoardId, ThreadKey, Option[String], Option[String]) => Future[Vector[PosterLog]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      insertBoard: Board => Future[Boolean],
      appendPost: (BoardId, ThreadKey, Post, PosterLog, ThreadState) => Future[PostAppend],
      insertThread: (Thread, BbsSettings) => Future[Boolean],
      updatePosted: (BoardId, ThreadKey, Int, Int, Int, Long) => Future[Boolean],
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      updateList: Thread => Future[Unit],
      advanceBoard: (BoardId, Long) => Unit,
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
        case None            => writeAfter(deps, posting, readRecent(deps, posting, reservation))(postsOf(posting), isStopped(posting))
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
        deps.advanceBoard(posting.boardId, posting.post.createdAt)
        for {
          _ <- deps.insertRecentPost(posting.recentPost(number))
          _ <- posting.kind match {
            case ThreadPostingKind.Create(_, Some(_)) => deps.addTatesugi(posting.boardId, groupRecord(posting))
            case _                                    => Future.unit
          }
          _ <- release()
          _ <- deps.deleteOldRecentPosts(posting.post.createdAt, RecentPostsKept)
        } yield ()
      case _ => release()
    }
    settled.recover { case NonFatal(_) => () }.flatMap(_ => Future.fromTry(result))
  }

  /**
    * スレ立て規制を判定します
    *
    * 返信と、規制を免除される投稿者は判定しない
    */
  private def creationRejection(
      deps: Dependencies,
      posting: ThreadPosting,
      reservation: Option[PostReservation]
  ): Future[Option[ThreadCreationRejection]] =
    posting.kind match {
      case ThreadPostingKind.Create(_, Some(limit)) =>
        readCreations(deps, posting, limit, reservation.fold(Vector.empty)(_.creators)).map(limit.check(posting.title, posting.poster, _))
      case _ => Future.successful(None)
    }

  private def readCreations(
      deps: Dependencies,
      posting: ThreadPosting,
      limit: ThreadCreationLimit,
      pending: Vector[RecentPoster]
  ): Future[ThreadCreationHistory] = {
    val settings = limit.settings
    val now = posting.post.createdAt
    val board = posting.boardId
    def keyAt(seconds: Long): Option[ThreadKey] = ThreadKey.create(seconds).toOption
    val duplicated = keyAt(now / 1000 - settings.copipeInterval).filter(_ => settings.copipeInterval > 0)
      .fold(Future.successful(false))(deps.existsSubject(board, posting.title, _))
    val latest = keyAt(now / 1000).filter(_ => settings.interval > 0)
      .fold(Future.successful(Option.empty[ThreadKey]))(deps.findLatestKey(board, _))
    val enabled = settings.tatesugi > 0
    val creators =
      if (enabled) deps.listThreadCreators(board, now - settings.reset * 1000L, PostRateLimit.HistoryLimit)
      else Future.successful(Vector.empty)
    val records = if (enabled) deps.listTatesugi(board, settings.tatesugi) else Future.successful(Vector.empty)
    for {
      sameTitle <- duplicated
      latestKey <- latest
      posters <- creators
      groups <- records
    } yield ThreadCreationHistory(sameTitle, latestKey, posters, groups, pending)
  }

  /**
    * 連投規制の判定に使う、スレの外の履歴
    *
    * @param posters 新しい順に並べた全板の直近の書き込みの投稿者（板で処理中の投稿枠を含む）
    * @param records SMB48の別リストのうち、投稿者とASNと都道府県の組が同じ記録
    * @param lastCopy 同じ本文の最後の書き込み時刻（Unixミリ秒）
    */
  private final case class Recent(posters: Vector[RecentPoster], records: Vector[RegulationRecord], lastCopy: Option[Long])

  private def readRecent(deps: Dependencies, posting: ThreadPosting, reservation: Option[PostReservation]): Future[Recent] =
    posting.rateLimit.fold(Future.successful(Recent(Vector.empty, Vector.empty, None))) { check =>
      val now = posting.post.createdAt
      val group = PosterGroup.of(posting.poster)
      val listed =
        if (check.lv >= PosterGroup.ExemptLv || !check.board.amount.isEnabled) Future.successful(Vector.empty)
        else readable(check, deps.listRateRecords(posting.boardId, now - check.board.amount.recordSeconds * 1000L))
      val copied = check.copipe.filter(_ => check.lv < PosterGroup.ExemptLv).fold(Future.successful(Vector.empty[Long])) { key =>
        readable(check, deps.findLastCopy(key.hash, key.level, now).map(_.toList.toVector))
      }
      val posters = readable(check, deps.listPosters(now - check.board.windowSeconds * 1000L, PostRateLimit.HistoryLimit))
      for {
        found <- posters
        records <- listed
        last <- copied
      } yield Recent(reservation.fold(found)(_.history(found)), records.filter(group.sameNetwork(_)), last.headOption)
    }

  /**
    * 通常の連投規制に掛かった投稿者を、SMB48の別リストに記録します
    *
    * 記録に失敗しても、拒否の結果は変えない
    */
  private def listRefused(deps: Dependencies, posting: ThreadPosting, rejection: PostRateRejection): Future[Unit] =
    posting.rateLimit.map(_.board.amount).filter(amount => amount.isEnabled && rejection.isListed).fold(Future.unit) { amount =>
      Future.delegate(deps.addRateRecord(posting.boardId, groupRecord(posting), posting.post.createdAt - amount.recordSeconds * 1000L))
        .recover { case NonFatal(_) => () }
    }

  private def groupRecord(posting: ThreadPosting): RegulationRecord = PosterGroup.of(posting.poster).record(posting.post.createdAt)

  private def postsOf(posting: ThreadPosting): Vector[Post] = posting.kind match {
    case ThreadPostingKind.Create(_, _)  => Vector.empty
    case ThreadPostingKind.Reply(thread) => thread.posts
  }

  private def isCreating(posting: ThreadPosting): Boolean = posting.kind match {
    case ThreadPostingKind.Create(_, _) => true
    case ThreadPostingKind.Reply(_)     => false
  }

  private def isStopped(posting: ThreadPosting): Boolean = posting.kind match {
    case ThreadPostingKind.Create(_, _)  => false
    case ThreadPostingKind.Reply(thread) => thread.stopped
  }

  /**
    * 連投規制を判定し、判定に使ったレスの直後に書き込みます
    *
    * 判定の後に他のレスが付くか、書き込める範囲でスレッドの状態が変わっていれば、読み直して判定からやり直す
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param recent 直近の書き込みと別リストの取得結果
    * @param posts 判定に使うレス
    * @param stopped 停止中のスレッドに書き込むか
    * @return 書き込みの結果
    */
  private def writeAfter(deps: Dependencies, posting: ThreadPosting, recent: Future[Recent])(
      posts: Vector[Post],
      stopped: Boolean
  ): Future[ThreadWriteResult] = {
    val last = posts.lastOption.fold(0)(_.resNo)
    if (last >= ThreadState.MaxResNo) Future.successful(ThreadWriteResult.Full)
    else judge(deps, posting, recent, posts).flatMap {
      case PostRateFlow.Verdict.Refuse(rejection) =>
        listRefused(deps, posting, rejection).map(_ => ThreadWriteResult.RateLimited(rejection))
      case PostRateFlow.Verdict.Swallow         => Future.successful(ThreadWriteResult.Swallowed(last + 1))
      case PostRateFlow.Verdict.Store(observed) =>
        append(deps, posting, ThreadState.writable(last, stopped)).flatMap {
          case PostAppend.Appended(number) => list(deps, posting, number, observed)
          case PostAppend.Stored(number)   => relist(deps, posting, number, observed)
          case PostAppend.Conflict(state)  => state.writeRejection(isCreating(posting), posting.starred) match {
              case Some(ThreadWriteRejection.DuplicateKey) => resume(deps, posting, observed)
              case Some(rejection)                         => Future.successful(ThreadWriteResult.Refused(rejection))
              case None                                    =>
                deps.listPosts(posting.boardId, posting.threadKey)
                  .flatMap(writeAfter(deps, posting, recent)(_, state.status == ThreadStatus.Stopped))
            }
        }
    }
  }

  private def judge(
      deps: Dependencies,
      posting: ThreadPosting,
      recent: Future[Recent],
      posts: Vector[Post]
  ): Future[PostRateFlow.Verdict] =
    posting.rateLimit.fold(Future.successful(PostRateFlow.Verdict.Store(Nil))) { check =>
      val logs = if (posts.isEmpty) Future.successful(Vector.empty)
      else readable(check, deps.listPosterLogs(posting.boardId, posting.threadKey, posting.log.accountId, posting.log.ip))
      recent.zip(logs).map { (found, posterLogs) =>
        PostRateFlow.judge(
          check,
          PostRateHistory(
            thread = PostRateLimit.threadHistory(posts, posterLogs, check.pass),
            board = PostRateLimit.postHistory(found.posters.filter(_.boardId == posting.boardId), check.pass),
            all = PostRateLimit.postHistory(found.posters, check.pass),
            records = found.records.map(_.createdAt / 1000.0),
            lastCopy = found.lastCopy.map(_ / 1000.0)
          ),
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

  private def append(deps: Dependencies, posting: ThreadPosting, expected: ThreadState): Future[PostAppend] = for {
    _ <- if (isCreating(posting)) deps.insertBoard(Board.initial(posting.boardId, posting.post.createdAt)) else Future.successful(false)
    appended <- deps.appendPost(posting.boardId, posting.threadKey, posting.post, posting.log, expected)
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
          posts <- deps.listPosts(posting.boardId, posting.threadKey)
          logs <- deps.listPosterLogs(posting.boardId, posting.threadKey, posting.log.accountId, posting.log.ip)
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
    * スレ立ての登録以外の失敗は、次の書き込みで反映されるので、書き込みの失敗にしない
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
          else find().map(_.filter(thread => !thread.isDeleted && thread.subject == created.subject))
        }.flatMap(_.fold(Future.successful(ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey))) { thread =>
          settled(deps.updateList(thread)).map(_ => written)
        })
      case ThreadPostingKind.Reply(_) =>
        settled(find().flatMap(_.fold(Future.unit) { thread =>
          val postedAt = if (posting.sage) thread.lastPostedAt else posting.post.createdAt
          for {
            _ <- deps.updatePosted(posting.boardId, posting.threadKey, number, thread.pv, thread.ccu, postedAt)
            updated <- find()
            _ <- updated.fold(Future.unit)(deps.updateList)
          } yield ()
        })).map(_ => written)
    }
  }

  /**
    * 保存済みの同じ投稿を、一覧に反映し直します
    *
    * 前の処理が一覧への反映の前に止まっていれば、ここで反映する
    * 削除済みのスレッドも、投稿を書き直さないように書き込み済みとして扱う
    *
    * @param deps 依存関係
    * @param posting 書き込む内容
    * @param number 保存済みのレス番号
    * @param observed 記録する判定
    * @return 書き込みの結果
    */
  private def relist(
      deps: Dependencies,
      posting: ThreadPosting,
      number: Int,
      observed: Seq[PostRateFinding]
  ): Future[ThreadWriteResult] = posting.kind match {
    case ThreadPostingKind.Create(settings, _) =>
      for {
        _ <- insertThread(deps, posting.createdThread, settings, InsertAttempts)
        thread <- deps.findThread(posting.boardId, posting.threadKey)
        _ <- settled(thread.fold(Future.unit)(deps.updateList))
      } yield ThreadWriteResult.Written(number, observed)
    case ThreadPostingKind.Reply(_) => list(deps, posting, number, observed)
  }

  /** 確定した書き込みの後の更新の失敗を、書き込みの結果に影響させない */
  private def settled(update: Future[Unit]): Future[Unit] = update.recover { case NonFatal(_) => () }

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
