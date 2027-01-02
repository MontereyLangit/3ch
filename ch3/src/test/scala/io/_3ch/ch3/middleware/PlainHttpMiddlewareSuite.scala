package io._3ch.ch3.middleware

import io._3ch.ch3.handler.HandlerTestKit
import munit.FunSuite

class PlainHttpMiddlewareSuite extends FunSuite {
  import HandlerTestKit.*

  private val Browser = "Mozilla/5.0 Chrome/142.0.0.0"
  private def redirected(url: String, userAgent: Option[String]) =
    PlainHttpMiddleware.redirect(request(url, userAgent.map("User-Agent" -> _).toList)).map(res =>
      (res.status, res.headers.get("Location"))
    )

  test("KB-53: 専ブラ以外のHTTPの要求を、パスとクエリを保ってHTTPSへ転送する") {
    val target = Some((308, "https://www.3ch.io/sample/?type=feed&q=http:"))
    assertEquals(redirected("http://www.3ch.io/sample/?type=feed&q=http:", Some(Browser)), target)
    assertEquals(redirected("http://www.3ch.io/sample/?type=feed&q=http:", None), target)
    assertEquals(redirected("http://www.3ch.io/", Some("Mozilla/5.0 Monazilla/1.00")), Some((308, "https://www.3ch.io/")))
    assertEquals(redirected("http://localhost.example/", Some(Browser)), Some((308, "https://localhost.example/")))
  }

  test("KB-53: 専ブラ、HTTPS、開発用のホストは転送しない") {
    assertEquals(redirected("http://www.3ch.io/sample/subject.txt", Some("Monazilla/1.00 2chMate/0.8.10")), None)
    for (
      url <- Seq(
        "https://www.3ch.io/",
        "http://localhost:8787/",
        "http://3ch.localhost/",
        "http://127.0.0.1:8787/",
        "http://192.168.0.2:8787/"
      )
    )
      assertEquals(redirected(url, Some(Browser)), None, url)
  }
}
