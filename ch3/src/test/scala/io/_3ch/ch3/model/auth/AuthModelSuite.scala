package io._3ch.ch3.model.auth

import io._3ch.ch3.common.model.auth.ClientTokenState
import io._3ch.ch3.model.entity.{AccountAuthState, AccountStatus, ClientToken, Session, SessionType}
import io._3ch.ch3.common.model.auth.EmailAddress
import munit.FunSuite

class AuthModelSuite extends FunSuite {
  private val none = AccountAuthState("a", AccountStatus.Active, 0, None, hasClientId = false, hasEmail = false, 0, None)

  test("最も信頼度の高い認証手段を使い、信頼済みOAuthはLv10を保証する") {
    assertEquals(AuthTrust.strongest(none), (AuthMethod.Anonymous, 0))
    assertEquals(AuthTrust.strongest(none.copy(hasEmail = true, oauthCount = 2, oauthTrust = Some(10))), (AuthMethod.OAuth, 10))
    assertEquals(AuthTrust.strongest(none.copy(hasEmail = true, oauthCount = 1, oauthTrust = Some(3))), (AuthMethod.Email, 3))
    assertEquals(AuthTrust.strongest(none.copy(oauthCount = 1, oauthTrust = None)), (AuthMethod.OAuth, 0))
    val lv = Seq(none, none.copy(hasClientId = true), none.copy(hasEmail = true), none.copy(oauthCount = 1, oauthTrust = Some(10)))
    assertEquals(lv.map(AuthTrust.guaranteedLv), Seq(0, 3, 3, 10))
  }

  test("専ブラトークンは、未使用・連携済み・期限切れ・失効を区別する") {
    val token = ClientToken("t", "a", None, "post", 0, 100, None, None)
    val states = Seq(token, token.copy(boundAt = Some(1)), token.copy(expiresAt = 50), token.copy(boundAt = Some(1), revokedAt = Some(2)))
    assertEquals(
      states.map(SessionPolicy.resolveTokenState(_, 50)),
      Seq(ClientTokenState.Unused, ClientTokenState.Linked, ClientTokenState.Expired, ClientTokenState.Revoked)
    )
    assertEquals(SessionPolicy.resolveTokenState(token.copy(revokedAt = Some(2)), 200), ClientTokenState.Revoked)
  }

  test("ユーザー名は小文字の英数字とアンダースコアの3～16文字") {
    assertEquals(Username.parse("Alice_1").map(_.value), Some("alice_1"))
    Seq("ab", "a" * 17, "a-b", " abc", "あいう", "").foreach(raw => assertEquals(Username.parse(raw), None, raw))
    assert(Username.parse("ADMIN").exists(Username.isReserved))
  }

  test("メールアドレスは小文字にし、Gmailの同じ受信箱をまとめる") {
    def parsed(raw: String) = EmailAddress.parse(raw).map(_.value)
    assertEquals(parsed(" User+tag@Example.COM "), Some("user+tag@example.com"))
    assertEquals(parsed("a.b.c+x@googlemail.com"), Some("abc@gmail.com"))
    Seq(
      "",
      "a",
      "@example.com",
      "a@",
      "a@b",
      "a..b@example.com",
      "a@exa mple.com",
      "a@example.com\nBcc: x@example.com",
      "+@gmail.com",
      s"${"a" * 65}@example.com"
    )
      .foreach(raw => assertEquals(parsed(raw), None, raw))
  }

  test("確認コードは空白とハイフンを除いた8桁の数字") {
    assertEquals(OneTimeCode.parse("1234 56-78"), Some("12345678"))
    Seq("1234567", "123456789", "1234567a", "").foreach(raw => assertEquals(OneTimeCode.parse(raw), None))
  }

  test("OAuthで保持する情報は、文字列にしたものから元に戻せる") {
    val attempt = OAuthAttempt("google", "s", "n", "v", OAuthPurpose.Link, "/a/", Some("id"), 5)
    assertEquals(OAuthAttempt.parse(OAuthAttempt.serialize(attempt)), Some(attempt))
    assertEquals(OAuthAttempt.parse(OAuthAttempt.serialize(attempt.copy(accountId = None))), Some(attempt.copy(accountId = None)))
    assertEquals(OAuthAttempt.parse("google"), None)
  }

  test("User-Agentの一致はWebのセッションだけに求め、Client-IDでは認証時のものとも比べる") {
    val web = Session("s", "a", None, SessionType.Web, Some("UA"), isDisabled = false, None, 0, 10, None)
    def check(session: Session, clientId: Option[String], userAgent: String) = SessionPolicy.check(session, clientId, userAgent, 5)
    assertEquals(check(web, None, "UA"), None)
    assertEquals(check(web, Some("UA"), "UA"), None)
    assertEquals(check(web, Some("Old"), "UA"), Some(SessionRejection.UserAgentMismatch))
    assertEquals(check(web.copy(`type` = SessionType.Client), Some("Old"), "New"), None)
  }

  test("IDトークンは発行者・対象・期限・発行時刻・nonceをすべて確かめる") {
    val token = GoogleIdToken("accounts.google.com", "client", "sub", 2000, 1000, "nonce")
    def verify(token: GoogleIdToken) = token.verify("client", "nonce", 1500000L)
    assertEquals(verify(token), Some(ExternalIdentity("https://accounts.google.com", "sub", None)))
    Seq(
      token.copy(iss = "https://evil.example"),
      token.copy(aud = "other"),
      token.copy(exp = 1500),
      token.copy(iat = 1801),
      token.copy(nonce = "other"),
      token.copy(sub = "")
    ).foreach(broken => assertEquals(verify(broken), None, broken.toString))
  }
}
