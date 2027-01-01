package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.model.auth.OAuthReturn
import io._3ch.bbsclient.model.auth.AuthError
import munit.FunSuite

import scala.scalajs.js.URIUtils
import scala.util.Try

class AuthModelSuite extends FunSuite {
  private def parse(hash: String) = OAuthReturn.parse(hash, value => Try(URIUtils.decodeURIComponent(value)).toOption)

  test("OAuthから戻ったときの結果だけをURLから読む") {
    assertEquals(parse("#auth=ok&username=%E3%81%82"), Some(OAuthReturn.Completed(Some("あ"))))
    assertEquals(parse("#auth=ok"), Some(OAuthReturn.Completed(None)))
    assertEquals(parse("#auth_error=oauth_failed"), Some(OAuthReturn.Failed(AuthError("oauth_failed"))))
    assertEquals(parse("#auth=ok&username=%E3"), Some(OAuthReturn.Completed(None)))
    Seq("", "#", "#123", "#board-search", "#auth=no").foreach(hash => assertEquals(parse(hash), None, hash))
  }

  test("User-Agentを利用者が見分けられる名前にする") {
    val windows = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    val iphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/604.1"
    assertEquals(UserAgentName.of(windows), "Chrome（Windows）")
    assertEquals(UserAgentName.of(s"$windows Edg/140.0.0.0"), "Edge（Windows）")
    assertEquals(UserAgentName.of(iphone), "Safari（iPhone）")
    assertEquals(UserAgentName.of("Monazilla/1.00 (JaneStyle/4.23)"), "JaneStyle/4.23")
    assertEquals(UserAgentName.of("Monazilla/1.00"), "Monazilla/1.00")
    assertEquals(UserAgentName.of(" "), "不明な端末")
    assertEquals(UserAgentName.of("x" * 100).length, 61)
  }

  test("入力の形はサーバーと同じ条件で調べる") {
    assertEquals(Seq("ab", "a" * 17, "a-b", "あいう").flatMap(AuthText.usernameProblem).size, 4)
    assertEquals(Seq("Alice_1", "abc").flatMap(AuthText.usernameProblem), Nil)
    assertEquals(AuthText.emailProblem(" a@example.com "), None)
    Seq("a@b", "a..b@example.com", "a@-example.com", "a" * 65 + "@example.com", "+tag@gmail.com").foreach { input =>
      assert(AuthText.emailProblem(input).nonEmpty, input)
    }
    assertEquals(AuthText.normalizeCode("１２ 34-5"), "12345")
  }
}
