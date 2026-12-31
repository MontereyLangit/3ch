package io._3ch.bbs.service.posting

import io._3ch.bbs.model.auth.{AccountEvent, AuthContext}
import io._3ch.bbs.model.entity.{AccountExp, AccountLog, AccountPostAudit, LatestPost}
import io._3ch.bbs.model.posting.{PhoebeLevel, PostingContext, ThreadPosting}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 投稿本体の保存とは別に行う、Account DOとD1への記録
  *
  * @param read アカウントの投稿規制の状態の取得
  * @param record 投稿規制の状態と直近の投稿の保存
  * @param experience 経験値の取得
  * @param promote Lvの変更（変更前のLvが一致する場合だけ）
  * @param reset 経験値の初期化
  * @param audit アカウント操作の記録の追加
  * @param renew セッションの延長と、出し直すCookieの生成
  * @param newId 記録のIDの生成
  * @param failure 失敗した記録の通知
  */
final class PostingActivity(
    read: String => Future[Option[AccountPostAudit]],
    record: (String, AccountPostAudit, LatestPost) => Future[Unit],
    experience: (String, Long) => Future[AccountExp],
    promote: (String, Int, Int, Long) => Future[Boolean],
    reset: (String, Long) => Future[Unit],
    audit: AccountLog => Future[Unit],
    renew: AuthContext => Future[Option[String]],
    newId: () => String,
    failure: String => Unit
) {

  /**
    * 記録を試み、失敗したら代わりの値を返します
    *
    * 送信済みのレスの再投稿を促さないため、失敗は呼び出し元に伝えない
    * 失敗時に資格情報や例外本文を出さない
    */
  private def attempt[A](target: String, fallback: A)(f: => Future[A]): Future[A] =
    Future.delegate(f).recover { case NonFatal(_) => failure(target); fallback }

  /**
    * 全板で最後に成功した投稿の時刻を取得します
    *
    * @param id 内部アカウントID
    * @return 投稿の時刻（Unixミリ秒）
    */
  def lastPosted(id: String): Future[Option[Long]] = read(id).map(_.flatMap(_.lastPosted))

  /**
    * 投稿の拒否、確認、吸い込みなどを履歴に記録します
    *
    * 投稿者が未確定の場合はIDを記録しない
    * 記録に失敗してもFutureは成功
    *
    * @param ctx 投稿処理の途中の状態
    * @param name 出来事の識別子
    * @param now 現在時刻（Unixミリ秒）
    */
  def event(ctx: PostingContext, name: String, now: Long): Future[Unit] =
    attempt("account_logs", ()) {
      audit(AccountLog(newId(), ctx.auth.map(_.accountId), name, None, None, None, now))
    }

  /**
    * 書き込んだレスをもとに、経験値、直近の投稿、セッションを更新します
    *
    * ctxのレス番号は保存済みの番号であること
    * 条件を満たせばLvを上げる
    * 記録やセッションの更新に失敗してもFutureは成功
    *
    * @param ctx 書き込み後の状態
    * @param posting 書き込んだ内容
    * @return セッションのCookieを反映した状態
    */
  def written(ctx: PostingContext, posting: ThreadPosting): Future[PostingContext] =
    ctx.auth.fold(Future.successful(ctx)) { auth =>
      val now = posting.post.createdAt
      val id = auth.accountId
      val latest = LatestPost(Some(auth.session.id), posting.boardId, posting.threadKey, ctx.number, now)
      for {
        _ <- attempt("post_activity", ()) {
          for {
            previous <- read(id)
            _ <- record(id, PostingActivity.next(previous, posting), latest)
            exp <- experience(id, now)
            _ <- PhoebeLevel.promotion(auth.lv, auth.isAuthenticated, auth.profile.account.emailVerifiedAt.nonEmpty, exp, now)
              .fold(Future.unit) { level =>
                promote(id, auth.lv, level, now).flatMap { changed =>
                  if (!changed) Future.unit
                  else for {
                    _ <- attempt("account_exps", ())(reset(id, now))
                    _ <- audit(AccountLog(newId(), Some(id), AccountEvent.LvChanged.code, Some(auth.lv), Some(level), None, now))
                  } yield ()
                }
              }
          } yield ()
        }
        cookie <- attempt("renew", Option.empty[String])(renew(auth))
      } yield ctx.copy(sessionCookie = cookie.orElse(ctx.sessionCookie))
    }
}

/**
  * 投稿規制の状態の組み立て
  */
object PostingActivity {

  /**
    * 今回の投稿を反映した投稿規制の状態を作ります
    *
    * 投稿数、文字数、スレ立て数は、数え始めから1時間を過ぎたら数え直す
    * スレ立て以外では前回のスレ立て情報を維持する
    *
    * @param previous 直前の状態
    * @param posting 書き込んだ内容
    * @return 新しい状態
    */
  private[posting] def next(previous: Option[AccountPostAudit], posting: ThreadPosting): AccountPostAudit = {
    val post = posting.post
    val now = post.createdAt
    val old = previous.getOrElse(AccountPostAudit(None, None, None, None, None, None, 0, 0, 0, None, None))
    def current(start: Option[Long]): Boolean = start.exists(_ > now - 3600000L)
    val posts = current(old.recentlyPostsCountStarted)
    val threads = current(old.recentlyThreadCreationsCountStarted)
    val updated = old.copy(
      lastPostedMessage = Some(post.message),
      lastPostedMessage2 = old.lastPostedMessage,
      lastPosted = Some(now),
      recentlyPostsLengths = (if (posts) old.recentlyPostsLengths else 0) + post.message.length,
      recentlyPostsCounts = if (posts) old.recentlyPostsCounts + 1 else 1,
      recentlyPostsCountStarted = if (posts) old.recentlyPostsCountStarted else Some(now)
    )
    post.subject.fold(updated) { _ =>
      updated.copy(
        lastCreatedSubject = Some(posting.title.value),
        lastCreatedMessage = Some(post.message),
        lastCreated = Some(now),
        recentlyThreadCreationsCounts = if (threads) old.recentlyThreadCreationsCounts + 1 else 1,
        recentlyThreadCreationsCountStarted = if (threads) old.recentlyThreadCreationsCountStarted else Some(now)
      )
    }
  }
}
