package io._3ch.bbs.service.posting

import io._3ch.bbs.model.auth.{AccountEvent, AuthContext}
import io._3ch.bbs.model.entity.{AccountExp, AccountLog, AccountPostAudit, LatestPost}
import io._3ch.bbs.model.posting.{PhoebeLevel, PostingContext, ThreadPosting}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/** 投稿本体の保存と独立したAccount DO・D1への記録 */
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

  /** 送信済みのレスの再投稿を促さない。失敗時に資格情報や例外本文を出さない */
  private def attempt[A](target: String, fallback: A)(f: => Future[A]): Future[A] =
    Future.delegate(f).recover { case NonFatal(_) => failure(target); fallback }

  /** 全板で最後に成功した投稿の時刻 */
  def lastPosted(id: String): Future[Option[Long]] = read(id).map(_.flatMap(_.lastPosted))

  /** 投稿拒否・確認・吸い込みの履歴。投稿者が未確定の場合はIDを記録しない */
  def event(ctx: PostingContext, name: String, now: Long): Future[Unit] =
    attempt("account_logs", ()) {
      audit(AccountLog(newId(), ctx.auth.map(_.accountId), name, None, None, None, now))
    }

  /** 保存済みのレス番号でのみ経験値・直近投稿とセッションを更新する */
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

object PostingActivity {

  /** 一時間の集計窓。スレ立て以外では前回のスレ立て情報を維持する */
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
    post.subject.fold(updated) { title =>
      updated.copy(
        lastCreatedSubject = Some(title.value),
        lastCreatedMessage = Some(post.message),
        lastCreated = Some(now),
        recentlyThreadCreationsCounts = if (threads) old.recentlyThreadCreationsCounts + 1 else 1,
        recentlyThreadCreationsCountStarted = if (threads) old.recentlyThreadCreationsCountStarted else Some(now)
      )
    }
  }
}
