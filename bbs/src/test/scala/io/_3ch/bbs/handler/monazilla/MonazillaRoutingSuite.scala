package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.durable.DurableTestKit
import io._3ch.bbs.handler.HandlerTestKit.*
import io._3ch.bbs.handler.PublicText
import munit.FunSuite
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 専ブラ向け route のパスパラメータの検証と、route に一致しない要求のフォールバック */
class MonazillaRoutingSuite extends FunSuite {

  override def beforeEach(context: BeforeEach): Unit = installCaches()
  override def afterEach(context: AfterEach): Unit = restoreCaches()

  private def fetch(path: String, method: String = "GET"): Future[js.Dynamic] =
    fetchPublic(request(s"http://x$path", method = method), DurableTestKit.newEnv().worker)

  private def assertNotFound(path: String, method: String = "GET"): Future[Unit] =
    fetch(path, method).flatMap { res =>
      text(res).map { body =>
        assertEquals(status(res), 404, path)
        assertEquals(header(res, "content-type"), Some("text/html;charset=UTF-8"), path)
        assertEquals(body, PublicText.respond404(path), path)
      }
    }

  for (
    path <- List(
      "/bad.board/subject.txt",
      "/bad.board/head.txt",
      "/bad.board/SETTING.TXT",
      "/bad.board/dat/1234567890.dat",
      "/bad.board/kako/subject.txt",
      "/bad.board/kako/2020/subject.txt"
    )
  ) {
    test(s"板 ID の形式が違えば、どの route にも一致しないときと同じ 404: $path") {
      assertNotFound(path)
    }
  }

  for (
    path <- List(
      "/board1/dat/123.dat",
      "/board1/dat/12345678901.dat",
      "/board1/dat/1234567890",
      "/board1/dat/1234567890.txt",
      "/board1/dat/abcdefghij.dat"
    )
  ) {
    test(s"dat のファイル名が {数字10桁}.dat でなければ 404: $path") {
      assertNotFound(path)
    }
  }

  for (path <- List("/board1/kako/20x0/subject.txt", "/board1/kako/20200/subject.txt", "/board1/kako/202/subject.txt")) {
    test(s"過去ログの年が数字 4 桁でなければ 404: $path") {
      assertNotFound(path)
    }
  }

  for (
    path <- List(
      "/board1/subject.txtX",
      "/board1/dat/1234567890.datX",
      "/board1/head.txtX",
      "/board1/SETTING.TXTX",
      "/bbsmenu.htmlX"
    )
  ) {
    test(s"末尾に余計な文字があるパスは前方一致せず 404: $path") {
      assertNotFound(path)
    }
  }

  for (
    path <- List(
      "/bbsmenu.html",
      "/headline/subject.txt",
      "/board1/subject.txt",
      "/board1/dat/1234567890.dat",
      "/board1/kako/subject.txt",
      "/board1/kako/2020/subject.txt",
      "/board1/head.txt",
      "/board1/SETTING.TXT"
    )
  ) {
    test(s"GET 以外は route に一致せず 404: POST $path") {
      assertNotFound(path, "POST")
    }
  }

  test("板 ID が headline のとき /headline/subject.txt は板の subject.txt ではなく全板の新着一覧を返す") {
    val env = DurableTestKit.newEnv()
    env.putR2("headline.txt", "1700000000\nboard1<>Board One<>1700000000<>ThreadTitle<>lastmsg\n")
    fetchPublic(request("http://x/headline/subject.txt"), env.worker).flatMap(text).map { body =>
      assert(body.contains("board1<>Board One<>"), body)
    }
  }

  test("HEAD は GET の handler が答える") {
    val env = DurableTestKit.newEnv()
    env.putR2("board1/head.txt", "ローカルルールです")
    fetchPublic(request("http://x/board1/head.txt", method = "HEAD"), env.worker).map { res =>
      assertEquals(status(res), 200)
      assertEquals(header(res, "content-type"), Some("text/plain;charset=Shift_JIS"))
    }
  }
}
