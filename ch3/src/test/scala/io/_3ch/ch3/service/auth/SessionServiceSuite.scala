package io._3ch.ch3.service.auth

import io._3ch.ch3.common.model.auth.ClientTokenState
import io._3ch.ch3.model.auth.{AuthClient, SessionRejection}
import io._3ch.ch3.model.entity.{AccountRole, AccountStatus, Role}
import io._3ch.ch3.repository.impl.{AccountRepository, RoleRepository}
import io._3ch.ch3.service.auth.SessionService.{Resolution, RevokeAllInput, RevokeInput}
import io._3ch.ch3.common.model.BoardId
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * セッションの検証・発行・延長・失効のテスト
  *
  * 実際のリポジトリと DO で確かめる
  */
class SessionServiceSuite extends FunSuite {
  import AuthTestKit.Day

  private def reason(resolution: Resolution): Option[SessionRejection] = resolution match {
    case Resolution.Anonymous(reason) => reason
    case other                        => fail(s"unexpected $other")
  }

  test("発行したCookieからアカウント・Lv・板ごとの権限を解決し、発行を記録する") {
    val kit = new AuthTestKit
    val news = BoardId.create("news").toOption.get
    val live = BoardId.create("live").toOption.get
    for {
      profile <- kit.clientAccount()
      _ <- RoleRepository.grant(kit.env)(AccountRole("r", profile.account.id, Role.Deleter, Vector(news), kit.now))
      issued <- kit.signIn(profile)
      resolved <- kit.resolve(issued.credential.value)
    } yield resolved match {
      case Resolution.Active(context) =>
        assertEquals(context.accountId, profile.account.id)
        assert(context.isAuthenticated && !context.isRegistered)
        assertEquals((context.rolesOn(news), context.rolesOn(live)), (Vector(Role.Deleter), Vector.empty))
        assert(!issued.credential.value.contains(profile.account.id), "内部アカウントIDをCookieに出さない")
        assertEquals(
          kit.logs("session_logs").map(row => (row("event"), row("auth_method"), row("ip"))),
          Vector(("issued", "client_id", "192.0.2.1"))
        )
        assert(!kit.logs("session_logs").toString.contains(issued.credential.value))
      case other => fail(s"unexpected $other")
    }
  }

  test("Cookieが無い・改竄・別のUser-Agent・期限切れ・失効済みを区別する") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      issued <- kit.signIn(profile)
      value = issued.credential.value
      none <- SessionService.resolve(kit.sessions).run(SessionService.Attempt(None, kit.client))
      broken <- kit.resolve((if (value.head == 'A') "B" else "A") + value.tail)
      short <- kit.resolve("x")
      agent <- kit.resolve(value, AuthClient("192.0.2.1", "Other"))
      address <- kit.resolve(value, AuthClient("198.51.100.9", kit.client.userAgent))
      _ = kit.now += 30 * Day
      expired <- kit.resolve(value)
      _ = kit.now -= 30 * Day
      revoked <- SessionService.revoke(kit.sessions).run(RevokeInput(profile.account.id, issued.context.session.id, kit.client))
      twice <- SessionService.revoke(kit.sessions).run(RevokeInput(profile.account.id, issued.context.session.id, kit.client))
      after <- kit.resolve(value)
    } yield {
      assertEquals(reason(none), None)
      assertEquals(reason(broken), Some(SessionRejection.Malformed))
      assertEquals(reason(short), Some(SessionRejection.Malformed))
      assertEquals(reason(agent), Some(SessionRejection.UserAgentMismatch))
      assert(address.isInstanceOf[Resolution.Active], "IPの変化では失効しない")
      assertEquals(reason(expired), Some(SessionRejection.Expired))
      assertEquals((revoked, twice), (true, false))
      assertEquals(reason(after), Some(SessionRejection.Revoked))
      assertEquals(kit.column("session_logs", "event"), Vector("issued", "revoked"))
    }
  }

  test("専ブラトークンの平文はセッションのCookieとして使えない") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      issued <- kit.signIn(profile)
      token <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(issued.context, kit.client))
      resolved <- kit.resolve(token.toOption.get.credential.value)
    } yield assertEquals(reason(resolved), Some(SessionRejection.Malformed))
  }

  test("同じUser-Agentは2件、全体は5件までで、古いセッションから失効する") {
    val kit = new AuthTestKit
    def from(name: String): AuthClient = AuthClient("192.0.2.1", name)
    // 同じ時刻の発行でも、発行したばかりのセッションは残る
    def signIn(names: Seq[String]) = kit.clientAccount().flatMap { profile =>
      names.foldLeft(Future.successful(Vector.empty[SessionService.Issued])) { (done, name) =>
        done.flatMap(all => kit.signIn(profile, from(name)).map(all :+ _))
      }.flatMap(issued =>
        SessionService.list(kit.sessions).run(profile.account.id).map(active => (issued.map(_.context.session.id), active.map(_.id).toSet))
      )
    }
    for {
      (same, sameActive) <- signIn(Seq("a", "a", "a"))
      (many, manyActive) <- signIn(Seq("a", "b", "c", "d", "e", "f"))
    } yield {
      assertEquals(sameActive.size, 2)
      assert(sameActive.contains(same.last))
      assertEquals(manyActive.size, 5)
      assert(manyActive.contains(many.last))
      assertEquals(kit.column("session_logs", "event").count(_ == "limit_exceeded"), 2)
    }
  }

  test("停止したアカウントは有効なセッションと区別し、権限も使えない") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      _ <- RoleRepository.grant(kit.env)(AccountRole("r", profile.account.id, Role.Regulater, Vector.empty, kit.now))
      issued <- kit.signIn(profile)
      _ <- AccountRepository.updateStatus(kit.env)(profile.account.id, AccountStatus.Suspended, kit.now)
      resolved <- kit.resolve(issued.credential.value)
    } yield resolved match {
      case Resolution.Restricted(context) =>
        assertEquals(context.status, AccountStatus.Suspended)
        assertEquals(context.rolesOn(BoardId.create("news").toOption.get), Vector.empty)
      case other => fail(s"unexpected $other")
    }
  }

  test("セッションは1日以上たってから延長し、失効したものは延長しない") {
    val kit = new AuthTestKit
    def context(cookie: String) = kit.resolve(cookie).map {
      case Resolution.Active(context) => context
      case other                      => fail(s"unexpected $other")
    }
    for {
      profile <- kit.clientAccount()
      issued <- kit.signIn(profile)
      early <- SessionService.renew(kit.sessions).run(issued.context)
      _ = kit.now += 29 * Day
      old <- context(issued.credential.value)
      renewed <- SessionService.renew(kit.sessions).run(old)
      _ = kit.now += 29 * Day
      still <- context(issued.credential.value)
      _ <- SessionService.revokeAll(kit.sessions).run(RevokeAllInput(profile.account.id, None, kit.client))
      revoked <- SessionService.renew(kit.sessions).run(still)
    } yield {
      assertEquals(early, None)
      assertEquals(renewed, Some(AuthTestKit.Start + 59 * Day))
      assertEquals(revoked, None)
    }
  }

  test("全セッションの失効は、指定した1件だけを残し、未使用の専ブラトークンも失効させる") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      first <- kit.signIn(profile)
      second <- kit.signIn(profile, AuthClient("192.0.2.1", "Other"))
      _ <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(first.context, kit.client))
      count <- SessionService.revokeAll(kit.sessions).run(RevokeAllInput(profile.account.id, Some(first.context.session.id), kit.client))
      active <- SessionService.list(kit.sessions).run(profile.account.id)
      tokens <- ClientTokenService.list(kit.tokens).run(profile.account.id)
      old <- kit.resolve(second.credential.value, AuthClient("192.0.2.1", "Other"))
    } yield {
      assertEquals(count, 1)
      assertEquals(active.map(_.id), Vector(first.context.session.id))
      assertEquals(tokens.map { case (_, state) => state }, Vector(ClientTokenState.Revoked))
      assertEquals(reason(old), Some(SessionRejection.Revoked))
    }
  }

  test("ストレージの読み取りに失敗したら、未認証にせず失敗を伝える") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      issued <- kit.signIn(profile)
      failing = kit.sessions.copy(findAccount = _ => Future.failed(new RuntimeException("down")))
      result <- SessionService.resolve(failing).run(SessionService.Attempt(Some(issued.credential.value), kit.client)).failed
    } yield assertEquals(result.getMessage, "down")
  }
}
