package io._3ch.ch3.service.auth

import io._3ch.ch3.common.model.auth.ClientTokenState
import io._3ch.ch3.model.auth.{AuthClient, AuthRejection, ClientTokenRejection, SessionRejection}
import io._3ch.ch3.model.entity.{AccountStatus, SessionType}
import io._3ch.ch3.repository.impl.AccountRepository
import io._3ch.ch3.service.auth.PostingAuthenticationService.{Attempt, Outcome}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 専ブラトークンの発行・引換と、bbs.cgi から呼ぶ認証のテスト
  *
  * 実際のリポジトリと DO で確かめる
  */
class PostingAuthenticationServiceSuite extends FunSuite {
  import AuthTestKit.Day

  private def issueToken(kit: AuthTestKit): Future[(SessionService.Issued, ClientTokenService.Issued)] = for {
    profile <- kit.clientAccount()
    web <- kit.signIn(profile)
    token <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(web.context, kit.client))
  } yield (web, token.toOption.get)

  private def authenticate(kit: AuthTestKit, cookie: Option[String], token: Option[String], client: AuthClient): Future[Outcome] =
    PostingAuthenticationService.authenticate(kit.posting).run(Attempt(cookie, token, client))

  private def redeem(kit: AuthTestKit, token: String, client: AuthClient) =
    ClientTokenService.redeem(kit.tokens).run(ClientTokenService.Attempt(token, client))

  test("トークンは投稿確認の後に一度だけ引き換えられ、以後はCookieで投稿できる") {
    val kit = new AuthTestKit
    for {
      (web, token) <- issueToken(kit)
      plain = token.credential.value
      first <- authenticate(kit, None, Some(plain), kit.browser)
      redeemed <- redeem(kit, plain, kit.browser)
      session = redeemed.toOption.get
      again <- redeem(kit, plain, kit.browser)
      cookie <- authenticate(kit, Some(session.credential.value), None, kit.browser)
      leftover <- authenticate(kit, Some(session.credential.value), Some(plain), kit.browser)
      updated <- authenticate(kit, Some(session.credential.value), None, AuthClient("198.51.100.1", "Monazilla/1.00 Jane2"))
      replayed <- authenticate(kit, None, Some(plain), kit.browser)
      otherCookie <- authenticate(kit, Some(web.credential.value), Some(plain), kit.client)
    } yield {
      assert(first.isInstanceOf[Outcome.ConfirmToken])
      assertEquals(session.context.sessionType, SessionType.Client)
      assertEquals(session.context.session.clientTokensId, Some(token.token.id))
      assertEquals(again.left.toOption, Some(ClientTokenRejection.AlreadyUsed))
      assert(cookie.isInstanceOf[Outcome.Active])
      assert(leftover.isInstanceOf[Outcome.Active], "引換済みのトークンが残っていても、対のCookieなら受け付ける")
      assert(updated.isInstanceOf[Outcome.Active], "専ブラにはUser-Agentの一致を求めない")
      assertEquals(replayed, Outcome.TokenRejected(ClientTokenRejection.AlreadyUsed))
      assertEquals(otherCookie, Outcome.TokenRejected(ClientTokenRejection.AlreadyUsed))
      assertEquals(
        kit.logs("client_token_logs").map(row => (row("result"), row("reason"))),
        Vector(("success", null)) ++ Vector.fill(3)(("failure", "token_already_used"))
      )
      assert(!kit.logs("client_token_logs").toString.contains(plain), "平文を記録しない")
      assert(!kit.logs("account_logs").toString.contains(plain), "平文を記録しない")
    }
  }

  test("同時に引き換えても、発行するセッションは1つだけ") {
    val kit = new AuthTestKit
    for {
      (web, token) <- issueToken(kit)
      results <- Future.sequence(Seq.fill(5)(redeem(kit, token.credential.value, kit.browser)))
      sessions <- SessionService.list(kit.sessions).run(web.context.accountId)
    } yield {
      assertEquals(results.count(_.isRight), 1)
      assertEquals(sessions.count(_.`type` == SessionType.Client), 1)
    }
  }

  test("引換後のセッションはトークンの元の期限を過ぎても使え、延長も両方に及ぶ") {
    val kit = new AuthTestKit
    for {
      (web, token) <- issueToken(kit)
      session <- redeem(kit, token.credential.value, kit.browser).map(_.toOption.get)
      _ = kit.now += 2 * Day
      // 他のトークンの発行で、期限の過ぎたトークンの後始末が動く
      _ <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(web.context, kit.client))
      active <- authenticate(kit, Some(session.credential.value), None, kit.browser)
      renewed <- SessionService.renew(kit.sessions).run(session.context)
      tokens <- ClientTokenService.list(kit.tokens).run(web.context.accountId)
    } yield {
      assert(active.isInstanceOf[Outcome.Active])
      assertEquals(renewed, Some(kit.now + 90 * Day))
      assertEquals(tokens.collectFirst { case (item, _) if item.id == token.token.id => item.expiresAt }, renewed)
    }
  }

  test("トークンとセッションは、どちらを失効させても両方使えなくなる") {
    val kit = new AuthTestKit
    for {
      (_, token) <- issueToken(kit)
      account = token.token.accountsId
      session <- redeem(kit, token.credential.value, kit.browser).map(_.toOption.get)
      revoked <- ClientTokenService.revoke(kit.tokens).run(ClientTokenService.RevokeInput(account, token.token.id, kit.client))
      byToken <- authenticate(kit, Some(session.credential.value), None, kit.browser)
      (_, second) <- issueToken(kit)
      paired <- redeem(kit, second.credential.value, kit.browser).map(_.toOption.get)
      _ <- SessionService.revoke(kit.sessions).run(
        SessionService.RevokeInput(paired.context.accountId, paired.context.session.id, kit.client)
      )
      bySession <- ClientTokenService.list(kit.tokens).run(paired.context.accountId)
    } yield {
      assert(revoked)
      assertEquals(byToken, Outcome.Anonymous(Some(SessionRejection.Revoked)))
      assertEquals(bySession.map { case (_, state) => state }, Vector(ClientTokenState.Revoked))
    }
  }

  test("未使用・期限切れ・失効済み・改竄されたトークンを区別し、Cookieに切り替えない") {
    val kit = new AuthTestKit
    for {
      (web, token) <- issueToken(kit)
      plain = token.credential.value
      broken <- authenticate(kit, Some(web.credential.value), Some("broken"), kit.client)
      noAgent <- redeem(kit, plain, AuthClient("192.0.2.2", " "))
      _ = kit.now += Day
      expired <- redeem(kit, plain, kit.browser)
      _ = kit.now -= Day
      _ <- ClientTokenService.revoke(kit.tokens).run(ClientTokenService.RevokeInput(web.context.accountId, token.token.id, kit.client))
      revoked <- redeem(kit, plain, kit.browser)
    } yield {
      assertEquals(broken, Outcome.TokenRejected(ClientTokenRejection.Malformed))
      assertEquals(noAgent.left.toOption, Some(ClientTokenRejection.UserAgentMissing))
      assertEquals(expired.left.toOption, Some(ClientTokenRejection.Expired))
      assertEquals(revoked.left.toOption, Some(ClientTokenRejection.Revoked))
      assert(kit.logs("client_token_logs").head("accounts_id") == null, "アカウントを特定できない失敗も記録する")
    }
  }

  test("後から使った古いトークンも、同じ専ブラの上限2件で失効しない") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      web <- kit.signIn(profile)
      tokens <- Seq(1, 2, 3).foldLeft(Future.successful(Vector.empty[ClientTokenService.Issued])) { (done, _) =>
        done.flatMap { all =>
          kit.now += 1
          ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(web.context, kit.client)).map(all :+ _.toOption.get)
        }
      }
      // 新しい順に使うので、最後に使うのは最も古いトークン
      sessions <- tokens.reverse.foldLeft(Future.successful(Vector.empty[SessionService.Issued])) { (done, token) =>
        done.flatMap { all =>
          kit.now += 1
          redeem(kit, token.credential.value, kit.browser).map(all :+ _.toOption.get)
        }
      }
      states <- Future.sequence(sessions.map(session => authenticate(kit, Some(session.credential.value), None, kit.browser)))
    } yield assertEquals(states.map(_.isInstanceOf[Outcome.Active]), Vector(false, true, true))
  }

  test("トークンの発行は、未認証・停止中のアカウントと、24時間に10件を超える分を拒否する") {
    val kit = new AuthTestKit
    def issue(session: SessionService.Issued) =
      ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(session.context, kit.client)).map(_.left.toOption)
    for {
      anonymous <- PostingAuthenticationService.issueAnonymous(kit.posting).run(kit.browser)
      refused <- issue(anonymous.toOption.get)
      web <- kit.clientAccount().flatMap(kit.signIn(_))
      results <- (1 to 11).foldLeft(Future.successful(Vector.empty[Option[ClientTokenRejection]])) { (done, _) =>
        done.flatMap(all => issue(web).map(all :+ _))
      }
      tokens <- ClientTokenService.list(kit.tokens).run(web.context.accountId)
    } yield {
      assertEquals(refused, Some(ClientTokenRejection.AccountUnavailable))
      assertEquals(results, Vector.fill(10)(None) :+ Some(ClientTokenRejection.RateLimited))
      assertEquals(tokens.count { case (_, state) => state == ClientTokenState.Unused }, 5)
      assertEquals(tokens.count { case (_, state) => state == ClientTokenState.Revoked }, 5)
    }
  }

  test("停止したアカウントのトークンとセッションは拒否する") {
    val kit = new AuthTestKit
    for {
      (_, used) <- issueToken(kit)
      session <- redeem(kit, used.credential.value, kit.browser).map(_.toOption.get)
      _ <- AccountRepository.updateStatus(kit.env)(session.context.accountId, AccountStatus.Suspended, kit.now)
      restricted <- authenticate(kit, Some(session.credential.value), None, kit.browser)
      (_, unused) <- issueToken(kit)
      _ <- AccountRepository.updateStatus(kit.env)(unused.token.accountsId, AccountStatus.Deleted, kit.now)
      refused <- redeem(kit, unused.credential.value, kit.browser)
    } yield {
      assert(restricted.isInstanceOf[Outcome.Restricted])
      assertEquals(refused.left.toOption, Some(ClientTokenRejection.AccountUnavailable))
    }
  }

  test("引換の失敗が続く接続元は、正しいトークンでも引き換えられない") {
    val kit = new AuthTestKit
    val attacker = AuthClient("2001:db8:0:1:0:0:0:1", "Monazilla/1.00 X")
    val neighbor = attacker.copy(ip = "2001:db8:0:1:9:9:9:9")
    for {
      (_, token) <- issueToken(kit)
      _ <- Future.sequence(Seq.fill(10)(redeem(kit, "broken", attacker)))
      limited <- redeem(kit, token.credential.value, neighbor)
      logged = kit.logs("client_token_logs").length
      other <- redeem(kit, token.credential.value, attacker.copy(ip = "2001:db8:0:10:0:0:0:1"))
    } yield {
      assertEquals(limited.left.toOption, Some(ClientTokenRejection.RateLimited))
      assertEquals(logged, 10, "制限中の試行は記録せず、制限を延ばさない")
      assert(other.isRight)
    }
  }

  test("未認証の専ブラは確認の後にセッションを得て、認証済みとは区別される") {
    val kit = new AuthTestKit
    for {
      before <- authenticate(kit, None, None, kit.browser)
      issued <- PostingAuthenticationService.issueAnonymous(kit.posting).run(kit.browser).map(_.toOption.get)
      after <- authenticate(kit, Some(issued.credential.value), None, kit.browser)
      noAgent <- PostingAuthenticationService.issueAnonymous(kit.posting).run(AuthClient("192.0.2.2", ""))
      rest <- Future.sequence(Seq.fill(9)(PostingAuthenticationService.issueAnonymous(kit.posting).run(kit.browser)))
      limited <- PostingAuthenticationService.issueAnonymous(kit.posting).run(kit.browser)
    } yield {
      assertEquals(before, Outcome.Anonymous(None))
      after match {
        case Outcome.Active(context) => assert(!context.isAuthenticated && context.lv == 0)
        case other                   => fail(s"unexpected $other")
      }
      assertEquals(noAgent.left.toOption, Some(AuthRejection.UserAgentMissing))
      assert(rest.forall(_.isRight))
      assertEquals(limited.left.toOption, Some(AuthRejection.RateLimited))
    }
  }
}
