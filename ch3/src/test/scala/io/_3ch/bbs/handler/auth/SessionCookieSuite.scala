package io._3ch.bbs.handler.auth

import io._3ch.bbs.handler.HandlerTestKit
import io._3ch.bbs.model.auth.AuthClient
import munit.FunSuite

class SessionCookieSuite extends FunSuite {
  private def request(headers: (String, String)*) = HandlerTestKit.request("https://www.3ch.io/", headers)

  test("WrtAgreementKeyの値だけを読む") {
    assertEquals(SessionCookie.read(request("Cookie" -> "PON=1; WrtAgreementKey=abc; XWrtAgreementKey=no")), Some("abc"))
    assertEquals(SessionCookie.read(request("Cookie" -> "XWrtAgreementKey=no; WrtAgreementKey=")), None)
    assertEquals(SessionCookie.read(request()), None)
  }

  test("KB-53: HTTPの専ブラにだけ、SecureとSameSiteの無いCookieを投稿用に発行する") {
    def issue(url: String, userAgent: String) =
      SessionCookie.issueForPosting(HandlerTestKit.request(url, Seq("User-Agent" -> userAgent)), "v", 61000, 1000)
    val monazilla = "Monazilla/1.00 2chMate/0.8.10"
    assertEquals(issue("http://www.3ch.io/test/bbs.cgi", monazilla), Some("WrtAgreementKey=v; Max-Age=60; Path=/; HttpOnly"))
    assertEquals(
      issue("https://www.3ch.io/test/bbs.cgi", monazilla),
      Some("WrtAgreementKey=v; Max-Age=60; Path=/; Secure; HttpOnly; SameSite=Lax")
    )
    assertEquals(issue("http://www.3ch.io/test/bbs.cgi", "Mozilla/5.0 Monazilla/1.00"), None)
  }

  test("HTTPSではSecureを付け、開発用のホスト以外のHTTPでは発行しない") {
    assertEquals(
      SessionCookie.issue("https://www.3ch.io/test/bbs.cgi", "v", 61000, 1000),
      Some("WrtAgreementKey=v; Max-Age=60; Path=/; Secure; HttpOnly; SameSite=Lax")
    )
    assertEquals(SessionCookie.issue("http://www.3ch.io/", "v", 61000, 1000), None)
    assertEquals(
      SessionCookie.issue("http://localhost:8787/", "v", 1000, 61000),
      Some("WrtAgreementKey=v; Max-Age=0; Path=/; HttpOnly; SameSite=Lax")
    )
    assertEquals(SessionCookie.clear("https://www.3ch.io/"), Some("WrtAgreementKey=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax"))
  }

  test("要求元のIPv6は展開し、偽装できる転送ヘッダーは使わない") {
    assertEquals(
      SessionCookie.client(request("CF-Connecting-IP" -> "2001:DB8::1", "User-Agent" -> "UA", "X-Forwarded-For" -> "192.0.2.9")),
      AuthClient("2001:db8:0:0:0:0:0:1", "UA")
    )
    assertEquals(SessionCookie.client(request("X-Forwarded-For" -> "192.0.2.9")).ip, "")
  }
}
