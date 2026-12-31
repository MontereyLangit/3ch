package io._3ch.bbs.handler

import io._3ch.bbs.model.posting.{PostingContext, PostingError, PostingIdentity}
import io._3ch.bbs.service.auth.AuthTestKit
import io._3ch.bbs.service.posting.ports.Admission
import io._3ch.common.model.BbsSettings
import io._3ch.common.model.posting.PostForm
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class PostingUserResolverSuite extends munit.FunSuite {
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
      PostingUserResolver.live(request, kit.env).admit(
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

  test("専ブラの投稿確認は、確認画面の Cookie と同じ内容の再送だけを受け付ける") {
    val kit = new AuthTestKit
    // 投稿の認証は実時刻を読むので、期限切れは Date.now を差し替えて確かめる
    val date = js.Dynamic.global.Date
    val clock = date.now
    val started = js.Date.now().toLong
    kit.now = started
    def resolve(cookie: Option[String], message: String = "example") = {
      val request = HandlerTestKit.request(
        "https://www.3ch.io/test/bbs.cgi",
        Seq("User-Agent" -> "Monazilla/1.00 (Test)", "CF-Connecting-IP" -> kit.client.ip) ++ cookie.map("Cookie" -> _)
      )
      PostingUserResolver.live(request, kit.env)
        .admit(ctx.copy(form = form.copy(isMonazilla = true, message = message)), settings(0), None)
    }
    def sent(admission: Admission): String = admission.asInstanceOf[Admission.Confirm].cookie.takeWhile(_ != ';')
    for {
      first <- resolve(None)
      cookie = sent(first)
      changed <- resolve(Some(cookie), message = "changed")
      forged <- resolve(Some(s"WrtConfirmKey=$started.forged"))
      _ = date.updateDynamic("now")((() => (started + 600000L).toDouble): js.Function0[Double])
      expired <- resolve(Some(cookie)).andThen { case _ => date.updateDynamic("now")(clock) }
      confirmed <- resolve(Some(cookie))
    } yield {
      assert(first.asInstanceOf[Admission.Confirm].cookie.endsWith("; Max-Age=300; Path=/; Secure; HttpOnly; SameSite=Lax"))
      Seq(changed, forged, expired).foreach(outcome => assert(outcome.isInstanceOf[Admission.Confirm]))
      assert(confirmed.isInstanceOf[Admission.Allowed])
    }
  }
}
