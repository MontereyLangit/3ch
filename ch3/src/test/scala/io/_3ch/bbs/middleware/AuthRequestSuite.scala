package io._3ch.bbs.middleware

import io._3ch.bbs.di.AuthDependencies
import io._3ch.bbs.di.WebAuthDependencies
import io._3ch.bbs.external.web.URL
import io._3ch.common.model.JsonObject
import io._3ch.bbs.handler.HandlerTestKit
import io._3ch.bbs.service.auth.{AuthTestKit, ClientTokenService}
import io._3ch.bbs.service.auth.SessionService.Resolution
import munit.FunSuite

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class AuthRequestSuite extends FunSuite {

  test("専ブラのセッションは、認証済みでも認証画面のAPIの操作には使えない") {
    val kit = new AuthTestKit
    val base = AuthDependencies.from(kit.env).get
    def current(resolution: Resolution) = AuthRequest(
      HandlerTestKit.request("https://www.3ch.io/"),
      new URL("https://www.3ch.io/"),
      JsonObject.empty,
      kit.client,
      resolution,
      base,
      new WebAuthDependencies(kit.env, HandlerTestKit.ctx, "www.3ch.io", base)
    ).current
    for {
      web <- kit.clientAccount().flatMap(kit.signIn(_))
      token <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(web.context, kit.client)).map(_.toOption.get)
      browser <-
        ClientTokenService.redeem(kit.tokens).run(ClientTokenService.Attempt(token.credential.value, kit.browser)).map(_.toOption.get)
    } yield {
      assert(browser.context.isAuthenticated)
      assertEquals(current(Resolution.Active(browser.context)), None)
      assertEquals(current(Resolution.Active(web.context)), Some(web.context))
      assertEquals(current(Resolution.Restricted(web.context)), None)
    }
  }
}
