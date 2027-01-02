package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.`do`.{AccountV2DurableObject, SqliteTestKit}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * AccountV2DurableObject のテスト
  *
  * Worker 側のリポジトリから呼び、node:sqlite 上で確かめる
  */
class AccountDoRepositorySuite extends FunSuite {
  // アラームは実時刻を使うので、期限は十分先の時刻にする
  private val T = 4000000000000L
  private val end = T + 1000000L

  private def session(id: String, at: Long): Session =
    Session(id, "a", None, SessionType.Web, Some("UA"), isDisabled = false, None, at, end, None)
  private def clientSession(id: String, token: String, at: Long, userAgent: String = "Jane"): Session =
    session(id, at).copy(clientTokensId = Some(token), `type` = SessionType.Client, userAgent = Some(userAgent))
  private def token(id: String, at: Long): ClientToken = ClientToken(id, "a", None, "post", at, end, None, None)

  test("セッションは上限を超えると発行の古い順に失効する") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- SessionRepository.issueSession(env.worker)("a", session("s1", T), "h1", 2, 5, None)
      _ <- SessionRepository.issueSession(env.worker)("a", session("s2", T + 1), "h2", 2, 5, None)
      _ <- SessionRepository.issueSession(env.worker)("a", session("s3", T + 2), "h3", 2, 5, None)
      oldest <- SessionRepository.findSession(env.worker)("a", "h1")
      newest <- SessionRepository.findSession(env.worker)("a", "h3")
      unknown <- SessionRepository.findSession(env.worker)("a", "none")
      all <- SessionRepository.listSessions(env.worker)("a")
    } yield {
      assertEquals(oldest, Some(session("s1", T).copy(isDisabled = true, revokedAt = Some(T + 2))))
      assertEquals(newest, Some(session("s3", T + 2)))
      assertEquals(unknown, None)
      assertEquals(all.map(_.id), Vector("s3", "s2", "s1"))
    }
  }

  test("専ブラトークンは一度だけ紐づけられ、セッションと一緒に失効する") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- SessionRepository.issueClientToken(env.worker)("a", token("t1", T), "th1", 5)
      issued <- SessionRepository.findClientToken(env.worker)("a", "th1")
      bound <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s1", "t1", T + 1), "h1", 5, 2)
      again <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s2", "t1", T + 2), "h2", 5, 2)
      missing <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s3", "t9", T + 2), "h3", 5, 2)
      boundToken <- SessionRepository.findClientToken(env.worker)("a", "th1")
      revoked <- SessionRepository.revokeSession(env.worker)("a", "s1", T + 3)
      twice <- SessionRepository.revokeSession(env.worker)("a", "s1", T + 4)
      revokedToken <- SessionRepository.findClientToken(env.worker)("a", "th1")
      sessions <- SessionRepository.listSessions(env.worker)("a")
    } yield {
      assertEquals(issued, Some(token("t1", T)))
      assertEquals((bound, again, missing), (Some(Vector.empty), None, None))
      assertEquals(boundToken, Some(token("t1", T).copy(userAgent = Some("Jane"), boundAt = Some(T + 1))))
      assertEquals((revoked, twice), (true, false))
      assertEquals(revokedToken.flatMap(_.revokedAt), Some(T + 3))
      assertEquals(sessions.map(_.id), Vector("s1"))
    }
  }

  test("同じUAの上限を超えると古いトークンとセッションが失効し、トークンの失効はセッションに及ぶ") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- Future.sequence((1 to 3).map(n => SessionRepository.issueClientToken(env.worker)("a", token(s"t$n", T + n), s"th$n", 5)))
      _ <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s1", "t1", T + 11), "h1", 5, 1)
      _ <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s2", "t2", T + 12, "Other"), "h2", 5, 1)
      _ <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s3", "t3", T + 13), "h3", 5, 1)
      sessions <- SessionRepository.listSessions(env.worker)("a")
      tokens <- SessionRepository.listClientTokens(env.worker)("a")
      revoked <- SessionRepository.revokeClientToken(env.worker)("a", "t2", T + 14)
      cascaded <- SessionRepository.findSession(env.worker)("a", "h2")
    } yield {
      assertEquals(sessions.map(s => (s.id, s.isDisabled)), Vector(("s3", false), ("s2", false), ("s1", true)))
      assertEquals(tokens.map(t => (t.id, t.revokedAt.isDefined)), Vector(("t3", false), ("t2", false), ("t1", true)))
      assert(revoked)
      assertEquals(cascaded.flatMap(_.revokedAt), Some(T + 14))
    }
  }

  private val audit = AccountPostAudit(Some("本文"), None, None, None, Some(T), None, 4, 1, 0, Some(T), None)
  private def latest(n: Int, session: Option[String]): LatestPost =
    LatestPost(session, BoardId.create("news").toOption.get, ThreadKey.create(1797724800L).toOption.get, n, T + n)

  test("書き込みの記録は投稿規制の状態・経験値・最新投稿・セッションに反映する") {
    val env = new SqliteTestKit.Env()
    for {
      none <- PostActivityRepository.findPostAudit(env.worker)("a")
      _ <- SessionRepository.issueSession(env.worker)("a", session("s1", T), "h1", 5, 5, None)
      _ <- PostActivityRepository.recordPost(env.worker)("a", audit, latest(1, Some("s1")))
      _ <- PostActivityRepository.recordPost(env.worker)("a", audit.copy(lastPostedMessage2 = Some("本文")), latest(2, None))
      _ <- PostActivityRepository.recordPost(env.worker)("a", audit.copy(recentlyPostsCounts = 3), latest(2, None))
      state <- PostActivityRepository.findPostAudit(env.worker)("a")
      exp <- PostActivityRepository.findExp(env.worker)("a", T + 9)
      posts <- PostActivityRepository.listLatestPosts(env.worker)("a", 10, None)
      own <- PostActivityRepository.listLatestPosts(env.worker)("a", 10, Some("s1"))
      posted <- SessionRepository.findSession(env.worker)("a", "h1")
      _ <- PostActivityRepository.resetExp(env.worker)("a", T + 10)
      reset <- PostActivityRepository.findExp(env.worker)("a", T + 11)
    } yield {
      assertEquals(none, None)
      assertEquals(state, Some(audit.copy(lastPostedMessage2 = Some("本文"))))
      assertEquals(exp, AccountExp(2, T + 1, T + 2))
      assertEquals(posts, Vector(latest(2, None), latest(1, Some("s1"))))
      assertEquals(own, Vector(latest(1, Some("s1"))))
      assertEquals(posted.flatMap(_.lastPosted), Some(T + 1))
      assertEquals(reset, AccountExp(0, T + 10, T + 10))
    }
  }

  test("記録に失敗した書き込みは、投稿規制の状態も経験値も変えない") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- PostActivityRepository.recordPost(env.worker)("a", audit, latest(1, Some("存在しないセッション"))).failed
      state <- PostActivityRepository.findPostAudit(env.worker)("a")
      posts <- PostActivityRepository.listLatestPosts(env.worker)("a", 10, None)
    } yield assertEquals((state, posts), (None, Vector.empty))
  }

  test("アラームは期限切れのセッションと、期限から7日たったトークンを消し、最新投稿は残す") {
    val env = new SqliteTestKit.Env()
    val now = js.Date.now().toLong
    val week = 7 * 86400000L
    for {
      _ <- SessionRepository.issueClientToken(env.worker)("a", token("t0", 0).copy(expiresAt = now - 1000), "th0", 5)
      _ <- SessionRepository.issueClientToken(env.worker)("a", token("t1", 1).copy(expiresAt = 100), "th1", 5)
      _ <- SessionRepository.bindClientToken(env.worker)("a", clientSession("s1", "t1", 2).copy(expiresAt = 100), "h1", 5, 2)
      _ <- SessionRepository.issueSession(env.worker)("a", session("s2", T), "h2", 5, 5, None)
      _ <- PostActivityRepository.recordPost(env.worker)("a", audit, latest(1, Some("s1")))
      scheduled = env.state("a").alarm
      _ = { env.state("a").alarm = None }
      _ <- new AccountV2DurableObject(env.state("a").state, env.worker).alarm().toFuture
      sessions <- SessionRepository.listSessions(env.worker)("a")
      tokens <- SessionRepository.listClientTokens(env.worker)("a")
      posts <- PostActivityRepository.listLatestPosts(env.worker)("a", 10, None)
    } yield {
      assertEquals(scheduled, Some((now - 1000 + week).toDouble))
      assertEquals(env.state("a").alarm, Some((now - 1000 + week).toDouble))
      assertEquals((sessions.map(_.id), tokens.map(_.id)), (Vector("s2"), Vector("t0")))
      assertEquals(posts, Vector(latest(1, None)))
    }
  }
}
