package io._3ch.ch3.service.posting

import io._3ch.ch3.di.PostingDependencies
import io._3ch.ch3.handler.HandlerTestKit
import io._3ch.ch3.model.posting.{PostingContext, PostingError, PostingIdentity}
import io._3ch.ch3.service.auth.{AuthTestKit, ClientTokenService}
import io._3ch.ch3.service.posting.ports.Admission
import io._3ch.ch3.common.model.BbsSettings
import io._3ch.ch3.common.model.posting.PostForm
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class PostingUserServiceSuite extends munit.FunSuite {
  private val form = PostForm(bbs = "sample", message = "example")
  private val ctx = PostingContext(form, PostingIdentity(None, "", "", "", "", "", "", "", "", ""), "0", "0")
  private def settings(lv: Int) = BbsSettings.parse(s"BBS_PHOEBE=$lv", "\n")

  test("Webの認証、板・スレLv、セッション種別、焼と取得失敗を実際の認証経路で判定する") {
    val kit = new AuthTestKit
    kit.now = js.Date.now().toLong
    val origin = "https://www.3ch.io"
    def resolve(value: String, level: Int = 0, thread: Option[Int] = None, client: Boolean = false, from: String = origin) = {
      val request = HandlerTestKit.request(
        origin + "/test/bbs.cgi",
        Seq(
          "Cookie" -> s"WrtAgreementKey=$value",
          "Origin" -> from,
          "User-Agent" -> kit.client.userAgent,
          "CF-Connecting-IP" -> kit.client.ip
        )
      )
      PostingDependencies.users(request, kit.env).admit(
        ctx.copy(form = form.copy(isMonazilla = client), settings = thread.fold(BbsSettings.parse("", "<>"))(settings)),
        settings(level),
        None
      )
    }
    def ban(text: String): Unit = kit.env.asInstanceOf[js.Dynamic].updateDynamic("POSTING_BANS")(js.Dynamic.literal(
      get = ((key: String) => js.Promise.resolve[String](text)): js.Function1[String, js.Promise[String]]
    ))
    for {
      profile <- kit.clientAccount()
      issued <- kit.signIn(profile)
      value = issued.credential.value
      missing <- resolve("")
      accepted <- resolve(value)
      board <- resolve(value, level = 1)
      thread <- resolve(value, thread = Some(1))
      overridden <- resolve(value, level = 1, thread = Some(0))
      wrong <- resolve(value, client = true)
      cross <- resolve(value, from = "https://example.org")
      _ = ban((kit.now + 60000L).toString)
      burned <- resolve(value)
      _ = ban("broken")
      broken <- resolve(value)
      _ = ban("1")
      expired <- resolve(value)
    } yield {
      assert(accepted.isInstanceOf[Admission.Allowed])
      assert(expired.isInstanceOf[Admission.Allowed])
      assert(overridden.isInstanceOf[Admission.Allowed])
      Seq(missing, board, thread, wrong, cross, broken).foreach(outcome => assert(outcome.isInstanceOf[Admission.Denied]))
      assertEquals(burned.asInstanceOf[Admission.Denied].error, PostingError.Burned)
    }
  }

  test("KB-53: 専ブラはHTTPでも確認画面を通れ、Webは拒否する") {
    val kit = new AuthTestKit
    kit.now = js.Date.now().toLong
    def resolve(userAgent: String, client: Boolean, cookie: Option[String]) = PostingDependencies.users(
      HandlerTestKit.request(
        "http://www.3ch.io/test/bbs.cgi",
        Seq("User-Agent" -> userAgent, "CF-Connecting-IP" -> kit.client.ip, "Origin" -> "http://www.3ch.io") ++ cookie.map("Cookie" -> _)
      ),
      kit.env
    ).admit(ctx.copy(form = form.copy(isMonazilla = client)), settings(0), None)
    for {
      prompt <- resolve("Monazilla/1.00 (Test)", true, None)
      cookie = prompt.asInstanceOf[Admission.Confirm].cookie
      confirmed <- resolve("Monazilla/1.00 (Test)", true, Some(cookie.takeWhile(_ != ';')))
      signed <- kit.clientAccount().flatMap(kit.signIn(_))
      web <- resolve(kit.client.userAgent, false, Some(s"WrtAgreementKey=${signed.credential.value}"))
    } yield {
      assert(cookie.endsWith("; Path=/; HttpOnly"), cookie)
      assert(confirmed.isInstanceOf[Admission.Allowed], confirmed.toString)
      assert(web.isInstanceOf[Admission.Denied], web.toString)
    }
  }

  test("専ブラには確認画面と一緒にセッションを発行し、その Cookie を付けた再送だけを受け付ける") {
    val kit = new AuthTestKit
    kit.now = js.Date.now().toLong
    val browser = kit.client.copy(userAgent = "Monazilla/1.00 (Test)")
    def resolve(cookie: Option[String], token: Option[String] = None) = {
      val request = HandlerTestKit.request(
        "https://www.3ch.io/test/bbs.cgi",
        Seq("User-Agent" -> browser.userAgent, "CF-Connecting-IP" -> browser.ip) ++ cookie.map("Cookie" -> _)
      )
      PostingDependencies.users(request, kit.env).admit(ctx.copy(form = form.copy(isMonazilla = true)), settings(0), token)
    }
    def sent(admission: Admission): String = admission.asInstanceOf[Admission.Confirm].cookie.takeWhile(_ != ';')
    for {
      prompt <- resolve(None)
      confirmed <- resolve(Some(sent(prompt)))
      again <- resolve(None)
      forged <- resolve(Some("WrtAgreementKey=forged"))
      web <- kit.clientAccount().flatMap(kit.signIn(_))
      token <- ClientTokenService.issue(kit.tokens).run(ClientTokenService.IssueInput(web.context, kit.client))
        .map(_.toOption.get.credential.value)
      exchanged <- resolve(None, Some(token))
      paired <- resolve(Some(sent(exchanged)), Some(token))
      reused <- resolve(None, Some(token))
    } yield {
      assert(prompt.asInstanceOf[Admission.Confirm].cookie.matches(
        "WrtAgreementKey=[^;]+; Max-Age=[0-9]+; Path=/; Secure; HttpOnly; SameSite=Lax"
      ))
      Seq(confirmed, paired).foreach(outcome => assert(outcome.isInstanceOf[Admission.Allowed], outcome.toString))
      assertNotEquals(sent(again), sent(prompt))
      Seq(forged, reused).foreach(outcome => assert(outcome.isInstanceOf[Admission.Denied], outcome.toString))
    }
  }
}
