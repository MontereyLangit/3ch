package io._3ch.ch3.service.auth

import io._3ch.ch3.model.auth.{AuthClient, AuthContext, AuthRejection, DeviceObservation}
import io._3ch.ch3.model.entity.{AccountRole, Role}
import io._3ch.ch3.repository.impl.{AccountRepository, AuditLogRepository, RoleRepository}
import io._3ch.ch3.common.model.BoardId
import io._3ch.ch3.common.model.device.{ClientFingerprint, ClientHints}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * Client-ID 認証と、認証に共通する試行制限・記録のテスト
  *
  * 実際のリポジトリと DO で確かめる
  */
class ClientIdServiceSuite extends FunSuite {
  private def authenticate(
      kit: AuthTestKit,
      token: String = "ok",
      device: Option[DeviceObservation] = Some(AuthTestKit.device),
      client: Option[AuthClient] = None,
      current: Option[AuthContext] = None
  ) = ClientIdService.authenticate(kit.clientId).run(ClientIdService.Input(token, device, client.getOrElse(kit.client), current))

  test("Turnstileと端末を確かめ、端末を紐づけたアカウントにLv3とセッションを与える") {
    val kit = new AuthTestKit
    for {
      issued <- authenticate(kit).map(_.toOption.get)
      account <- AccountRepository.find(kit.env)(issued.context.accountId)
      resolved <- kit.resolve(issued.credential.value)
    } yield {
      assertEquals(account.flatMap(_.clientId), Some(kit.client.userAgent))
      assert(account.exists(_.devicesId.nonEmpty))
      assertEquals((issued.context.lv, account.map(_.lv)), (3, Some(3)))
      assert(resolved.isInstanceOf[SessionService.Resolution.Active])
      assertEquals(
        kit.column("account_logs", "event"),
        Vector("created", "device_bound", "client_id_verified", "lv_changed")
      )
    }
  }

  test("Turnstileの失敗・端末情報の欠落と矛盾は、アカウントを作らずに記録する") {
    val kit = new AuthTestKit
    val fake = AuthTestKit.device.copy(hints = ClientHints(platform = "macOS"))
    for {
      turnstile <- authenticate(kit, token = "bad")
      missing <- authenticate(kit, device = None)
      empty <- authenticate(kit, device = Some(DeviceObservation(ClientFingerprint(os = kit.client.userAgent), ClientHints())))
      mismatch <- authenticate(kit, device = Some(fake))
    } yield {
      assertEquals(
        Vector(turnstile, missing, empty, mismatch).map(_.left.toOption),
        Vector(
          AuthRejection.TurnstileFailed,
          AuthRejection.DeviceMissing,
          AuthRejection.DeviceMissing,
          AuthRejection.DeviceRejected
        ).map(Some(_))
      )
      assertEquals(
        kit.column("auth_failed_logs", "reason"),
        Vector("turnstile_failed", "device_missing", "device_missing", "device_declaration_mismatch")
      )
      assert(kit.column("auth_failed_logs", "accounts_id").forall(_ == null))
      assertEquals(kit.logs("account_logs"), Vector.empty)
    }
  }

  test("Turnstileの設定が無ければ、検証を省かずに拒否する") {
    val kit = new AuthTestKit
    val deps = kit.clientId.copy(signIn = kit.signInDeps.copy(verifyTurnstile = None))
    ClientIdService.authenticate(deps).run(ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, None))
      .map(result => assertEquals(result.left.toOption, Some(AuthRejection.Unavailable)))
  }

  test("再認証は同じアカウントを引き継ぎ、最初の端末とLvを保ち、前のセッションを失効させる") {
    val kit = new AuthTestKit
    val other = AuthTestKit.device.copy(fingerprint = AuthTestKit.device.fingerprint.copy(screen = "800x600"))
    for {
      first <- authenticate(kit).map(_.toOption.get)
      _ <- AccountRepository.updateLv(kit.env)(first.context.accountId, 3, 7, kit.now)
      before <- AccountRepository.find(kit.env)(first.context.accountId)
      second <- authenticate(kit, device = Some(other), current = Some(first.context)).map(_.toOption.get)
      old <- kit.resolve(first.credential.value)
    } yield {
      assertEquals(second.context.accountId, first.context.accountId)
      assertEquals(second.context.profile.account.devicesId, before.flatMap(_.devicesId))
      assertEquals(second.context.lv, 7)
      assert(old.isInstanceOf[SessionService.Resolution.Anonymous])
    }
  }

  test("再認証は、同じUser-Agentの別の端末のセッションを失効させない") {
    val kit = new AuthTestKit
    for {
      other <- authenticate(kit).map(_.toOption.get)
      current <- kit.signIn(other.context.profile)
      _ <- authenticate(kit, current = Some(current.context))
      kept <- kit.resolve(other.credential.value)
      replaced <- kit.resolve(current.credential.value)
    } yield {
      assert(kept.isInstanceOf[SessionService.Resolution.Active])
      assert(replaced.isInstanceOf[SessionService.Resolution.Anonymous])
    }
  }

  test("Lvを変えられなかった認証は、次の認証でやり直す") {
    val kit = new AuthTestKit
    val failing = kit.clientId.copy(signIn = kit.signInDeps.copy(resetExp = (_, _) => Future.failed(new RuntimeException("down"))))
    for {
      profile <- kit.clientAccount()
      web <- kit.signIn(profile)
      input = ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, Some(web.context))
      _ <- ClientIdService.authenticate(failing).run(input).failed
      retried <- ClientIdService.authenticate(kit.clientId).run(input)
    } yield {
      assertEquals(retried.map(_.context.lv), Right(3))
      assertEquals(kit.column("account_logs", "event").count(_ == "lv_changed"), 1)
    }
  }

  test("接続元ごとに、1時間の認証回数と失敗回数を制限する") {
    val kit = new AuthTestKit
    val from = AuthClient("2001:db8:0:1:0:0:0:1", kit.client.userAgent)
    for {
      _ <- Future.sequence(Seq.fill(10)(authenticate(kit, client = Some(from))))
      many <- authenticate(kit, client = Some(from.copy(ip = "2001:db8:0:1:0:0:0:2")))
      _ <- Future.sequence(Seq.fill(20)(authenticate(kit, token = "bad")))
      failed <- authenticate(kit)
      _ = kit.now += 3600000L
      later <- authenticate(kit)
    } yield {
      assertEquals(many.left.toOption, Some(AuthRejection.RateLimited))
      assertEquals(failed.left.toOption, Some(AuthRejection.RateLimited))
      assert(later.isRight)
    }
  }

  test("1台の端末に多くのアカウントがあれば、拒否せずに記録する") {
    val kit = new AuthTestKit
    Seq.fill(6)(()).foldLeft(Future.successful(true)) { (done, _) => done.flatMap(ok => authenticate(kit).map(ok && _.isRight)) }.map {
      ok =>
        assert(ok)
        assertEquals(kit.column("account_logs", "event").count(_ == "device_shared"), 1)
    }
  }

  test("監査ログの保存に失敗しても、認証は続ける") {
    val kit = new AuthTestKit
    kit.sqlite.logging.exec("DROP TABLE account_logs")
    authenticate(kit).map(result => assert(result.isRight))
  }

  test("管理操作は、対象の板の権限を行使したときだけ許して記録する") {
    val kit = new AuthTestKit
    val news = BoardId.create("news").toOption.get
    val live = BoardId.create("live").toOption.get
    val deps = AdminAuditService.Dependencies(AuditLogRepository.add(kit.env)(_), kit.sessions.newId, kit.sessions.nowMillis)
    for {
      profile <- kit.clientAccount()
      _ <- RoleRepository.grant(kit.env)(AccountRole("r", profile.account.id, Role.Deleter, Vector(news), kit.now))
      granted <- SessionService.findProfile(kit.sessions).run(profile.account.id).map(_.get)
      issued <- kit.signIn(granted)
      input = AdminAuditService.Input(
        issued.context,
        Role.Deleter,
        Some(news),
        "delete_post",
        Some("post"),
        Some("news/1/2"),
        Map("reason" -> "\"荒らし\"")
      )
      allowed <- AdminAuditService.authorize(deps).run(input)
      otherBoard <- AdminAuditService.authorize(deps).run(input.copy(board = Some(live)))
      otherRole <- AdminAuditService.authorize(deps).run(input.copy(role = Role.Inspector))
      system <- AdminAuditService.authorize(deps).run(input.copy(board = None))
      failing <- AdminAuditService.authorize(deps.copy(addAudit = _ => Future.failed(new RuntimeException("down")))).run(input).failed
    } yield {
      assertEquals((allowed, otherBoard, otherRole, system), (true, false, false, false))
      assertEquals(failing.getMessage, "down")
      assertEquals(
        kit.logs("admin_audits").map(row => (row("roles"), row("operation"), row("details_json"))),
        Vector[(Any, Any, Any)](("""[{"role":"DELETER","boards":"news"}]""", "delete_post", """{"reason":"\"荒らし\""}"""))
      )
    }
  }
}
