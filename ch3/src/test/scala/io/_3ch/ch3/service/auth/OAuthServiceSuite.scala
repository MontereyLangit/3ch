package io._3ch.ch3.service.auth

import io._3ch.ch3.model.auth.{AuthContext, AuthRejection, ExternalIdentity, OAuthAttempt, OAuthPurpose}
import io._3ch.ch3.repository.ExternalIdentityProvider
import io._3ch.ch3.repository.impl.{AccountRepository, OAuthRepository}
import io._3ch.ch3.service.auth.OAuthService.{CallbackInput, Completed, Failed, StartInput, UnlinkInput}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * OAuth の登録・ログイン・連携・解除のテスト
  *
  * 応答を決めたプロバイダと実際のリポジトリで確かめる
  */
class OAuthServiceSuite extends FunSuite {

  /**
    * user パラメータの利用者として認証するプロバイダを作ります
    */
  private def provider(key: String, trust: Int): ExternalIdentityProvider = ExternalIdentityProvider(
    key,
    key,
    s"https://$key.example",
    trust,
    (attempt, _) => Future.successful(s"https://$key.example/?state=${attempt.state}"),
    (params, attempt, _) =>
      Future.successful(
        Option.when(params.get("state").contains(attempt.state))(ExternalIdentity(s"https://$key.example", params("user"), Some("nick")))
      )
  )

  private def deps(kit: AuthTestKit) = {
    val providers = Vector(provider("trusted", 10), provider("other", 3))
    kit.oauth.copy(providers = providers, deleteIdentity = OAuthRepository.deleteIdentity(kit.env)(_, _, providers.map(_.issuer)))
  }

  private def run(
      kit: AuthTestKit,
      name: String,
      user: String,
      current: Option[AuthContext] = None,
      purpose: OAuthPurpose = OAuthPurpose.SignIn
  ): Future[Either[AuthRejection, Completed]] =
    OAuthService.start(deps(kit)).run(StartInput(name, purpose, "/news/", "https://x/callback", kit.client, current)).flatMap {
      case Left(rejection) => Future.successful(Left(rejection))
      case Right(started)  =>
        val params = Map("state" -> started.url.split("state=").last, "user" -> user)
        OAuthService.complete(deps(kit)).run(CallbackInput(name, params, Some(started.attempt), "https://x/callback", kit.client, current))
          .map(_.left.map(_.rejection))
    }

  test("信頼済みOAuthは端末情報なしでLv10の正式なアカウントを作り、次からは同じアカウントでログインする") {
    val kit = new AuthTestKit
    for {
      first <- run(kit, "trusted", "u1").map(_.toOption.get)
      second <- run(kit, "trusted", "u1").map(_.toOption.get)
      other <- run(kit, "trusted", "u2").map(_.toOption.get)
    } yield {
      val account = first.issued.context.profile.account
      assert(first.issued.context.isRegistered)
      assertEquals((account.lv, account.devicesId, first.returnPath, first.suggestedUsername), (10, None, "/news/", Some("nick")))
      assertEquals(second.issued.context.accountId, account.id)
      assertNotEquals(other.issued.context.accountId, account.id)
      assertEquals(kit.sqlite.phoebe.prepare("SELECT * FROM devices").all().length, 0)
    }
  }

  test("Client-IDのアカウントは同じアカウントのまま正式登録になり、Client-IDへ戻れない") {
    val kit = new AuthTestKit
    for {
      client <- ClientIdService.authenticate(kit.clientId).run(
        ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, None)
      ).map(_.toOption.get)
      upgraded <- run(kit, "other", "u1", Some(client.context)).map(_.toOption.get)
      downgraded <- AccountRepository.authenticateClient(kit.env)(client.context.accountId, "UA", kit.now)
    } yield {
      val context = upgraded.issued.context
      assertEquals(context.accountId, client.context.accountId)
      assertEquals((context.profile.account.clientId, context.isRegistered, context.lv), (None, true, 3))
      assert(!downgraded)
    }
  }

  test("信頼済みでないOAuthの新規登録には、先にClient-ID認証が要る") {
    val kit = new AuthTestKit
    for {
      anonymous <- PostingAuthenticationService.issueAnonymous(kit.posting).run(kit.client).map(_.toOption.get)
      fresh <- run(kit, "other", "u1")
      unverified <- run(kit, "other", "u1", Some(anonymous.context))
    } yield assertEquals(
      Seq(fresh, unverified).map(_.left.toOption),
      Seq.fill(2)(Some(AuthRejection.DeviceVerificationRequired))
    )
  }

  test("連携は複数持て、最も高い信頼度でLvを上げ、解除してもLvを下げず、最後の1つは解除できない") {
    val kit = new AuthTestKit
    def unlink(account: String, id: String) = OAuthService.unlink(deps(kit)).run(UnlinkInput(account, id))
    for {
      client <- ClientIdService.authenticate(kit.clientId).run(
        ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, None)
      ).map(_.toOption.get)
      low <- run(kit, "other", "u1", Some(client.context)).map(_.toOption.get.issued.context)
      high <- run(kit, "trusted", "u2", Some(low), OAuthPurpose.Link).map(_.toOption.get.issued.context)
      identities <- OAuthService.list(deps(kit)).run(high.accountId)
      trusted = identities.find(_.oauthProvidersId == "trusted").get.id
      stranger <- unlink("someone", trusted)
      removed <- unlink(high.accountId, trusted)
      last <- unlink(high.accountId, identities.find(_.oauthProvidersId == "other").get.id)
      account <- AccountRepository.find(kit.env)(high.accountId)
    } yield {
      assertEquals((low.lv, high.lv, account.map(_.lv)), (3, 10, Some(10)))
      assertEquals(high.accountId, client.context.accountId)
      assertEquals(identities.length, 2)
      assertEquals((stranger, removed, last), (Left(AuthRejection.NotRemovable), Right(()), Left(AuthRejection.NotRemovable)))
    }
  }

  test("他のアカウントに連携済みの外部アカウントは連携できず、ログインでは登録済みのアカウントに足さない") {
    val kit = new AuthTestKit
    for {
      a <- run(kit, "trusted", "u1").map(_.toOption.get.issued.context)
      b <- run(kit, "trusted", "u2").map(_.toOption.get.issued.context)
      taken <- run(kit, "trusted", "u1", Some(b), OAuthPurpose.Link)
      separate <- run(kit, "trusted", "u3", Some(a)).map(_.toOption.get.issued.context)
      unsigned <- run(kit, "trusted", "u4", None, OAuthPurpose.Link)
    } yield {
      assertEquals(taken.left.toOption, Some(AuthRejection.IdentityTaken))
      assertNotEquals(separate.accountId, a.accountId)
      assertEquals(unsigned.left.toOption, Some(AuthRejection.SignInRequired))
    }
  }

  test("コールバックが同時に届いても、作るアカウントは1つだけ") {
    val kit = new AuthTestKit
    Future.sequence(Seq.fill(3)(run(kit, "trusted", "u1"))).map { results =>
      assert(results.exists(_.isRight))
      assertEquals(kit.sqlite.phoebe.prepare("SELECT * FROM accounts").all().length, 1)
      assertEquals(kit.sqlite.phoebe.prepare("SELECT * FROM oauth_identities").all().length, 1)
    }
  }

  test("保持した情報が無い・期限切れ・別のプロバイダ・別の利用者・stateの不一致は拒否して記録する") {
    val kit = new AuthTestKit
    def complete(name: String, attempt: Option[String], params: Map[String, String], current: Option[AuthContext] = None) =
      OAuthService.complete(deps(kit)).run(CallbackInput(
        name,
        params,
        attempt,
        "https://x/callback",
        kit.client,
        current
      )).map(_.left.toOption)
    for {
      owner <- run(kit, "trusted", "u1").map(_.toOption.get.issued.context)
      started <- OAuthService.start(deps(kit)).run(
        StartInput("trusted", OAuthPurpose.SignIn, "/news/", "https://x/callback", kit.client, None)
      ).map(_.toOption.get)
      linking <- OAuthService.start(deps(kit)).run(
        StartInput("trusted", OAuthPurpose.Link, "/news/", "https://x/callback", kit.client, Some(owner))
      ).map(_.toOption.get)
      params = Map("state" -> started.url.split("state=").last, "user" -> "u9")
      none <- complete("trusted", None, params)
      other <- complete("other", Some(started.attempt), params)
      state <- complete("trusted", Some(started.attempt), params.updated("state", "x"))
      stolen <- complete("trusted", Some(linking.attempt), Map("state" -> linking.url.split("state=").last, "user" -> "u9"))
      _ = kit.now += OAuthAttempt.Lifetime
      expired <- complete("trusted", Some(started.attempt), params)
    } yield {
      assertEquals(none, Some(Failed(AuthRejection.OAuthFailed, "/")))
      assertEquals(other, Some(Failed(AuthRejection.OAuthFailed, "/")))
      assertEquals(state, Some(Failed(AuthRejection.OAuthFailed, "/news/")))
      assertEquals(stolen, Some(Failed(AuthRejection.SignInRequired, "/news/")))
      assertEquals(expired, Some(Failed(AuthRejection.OAuthFailed, "/")))
      assertEquals(kit.column("auth_failed_logs", "reason"), Vector.fill(4)("oauth_failed"))
    }
  }

  test("無効にしたプロバイダは使えない") {
    val kit = new AuthTestKit
    for {
      _ <- run(kit, "trusted", "u1")
      _ = kit.sqlite.phoebe.exec("UPDATE oauth_providers SET is_enabled = 0")
      result <- run(kit, "trusted", "u1")
    } yield assertEquals(result.left.toOption, Some(AuthRejection.Unavailable))
  }

  test("OAuthだけのアカウントは、ユーザー名を一度だけ決められる") {
    val kit = new AuthTestKit
    def choose(context: AuthContext, name: String) =
      AccountService.chooseUsername(kit.account).run(AccountService.UsernameInput(context, name))
    for {
      a <- run(kit, "trusted", "u1").map(_.toOption.get.issued.context)
      b <- run(kit, "trusted", "u2").map(_.toOption.get.issued.context)
      chosen <- choose(a, "Alice")
      stale <- choose(a, "alice2")
      taken <- choose(b, "alice")
      client <- kit.clientAccount().flatMap(kit.signIn(_))
      unregistered <- choose(client.context, "carol")
    } yield {
      assertEquals(chosen, Right("alice"))
      assertEquals(Seq(stale, taken).map(_.left.toOption), Seq.fill(2)(Some(AuthRejection.UsernameTaken)))
      assertEquals(unregistered.left.toOption, Some(AuthRejection.SignInRequired))
    }
  }
}
