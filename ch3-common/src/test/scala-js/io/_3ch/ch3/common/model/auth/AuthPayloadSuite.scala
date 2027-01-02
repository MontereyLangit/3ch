package io._3ch.ch3.common.model.auth

import io._3ch.ch3.common.model.JsonObject
import scala.scalajs.js

class AuthPayloadSuite extends munit.FunSuite {
  private def parse(value: js.Object): JsonObject =
    JsonObject.parse(js.JSON.stringify(value)).getOrElse(fail("JSONオブジェクトではありません"))

  test("登録要求の送信項目と端末情報の検証結果を区別する") {
    val body = parse(new AuthPayload.Register("alice", "alice@example.org", "challenge", js.Dynamic.literal(os = "browser")))
    assertEquals(body.child("device").flatMap(_.text("os")), Some("browser"))
    val registration = new AuthPayload.Reader(body).readRegister(None)
    assertEquals(registration.username, "alice")
    assertEquals(registration.email, "alice@example.org")
    assertEquals(registration.turnstileToken, "challenge")
    assertEquals(registration.device, None)
  }

  test("OAuthの連携フラグは真偽値だけを受け付ける") {
    val request = new AuthPayload.Reader(parse(new AuthPayload.OAuth("google", "/test/", true))).readOAuth()
    assertEquals(request.provider, "google")
    assertEquals(request.returnPath, "/test/")
    assert(request.link)
    val invalid = new AuthPayload.Reader(parse(js.Dynamic.literal(link = "true", provider = 1))).readOAuth()
    assert(!invalid.link)
    assertEquals(invalid.provider, "")
    assertEquals(invalid.returnPath, "")
  }

  test("停止中のセッションではアカウントを操作できず、未設定の任意項目は送信しない") {
    val account = AccountView(true, false, None, false, false, "client_id", 3, false)
    val state = AuthState(true, true, Some(account), "", false, Nil)
    assertEquals(state.signedIn, None)
    val response = parse(state.toJson)
    assertEquals(response.text("status"), Some("restricted"))
    val json = response.child("account").getOrElse(fail("accountがありません"))
    assertEquals(json.number("lv"), Some(3d))
    assert(!json.stringify.contains("username"))
    assert(!json.stringify.contains("staff"))
  }
}
