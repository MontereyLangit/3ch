package io._3ch.ch3

import io._3ch.ch3.handler.HandlerTestKit.*
import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.views.BbsMenuView
import io._3ch.ch3.common.model.BoardId
import japgolly.scalajs.react.vdom.html_<^.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class MonazillaRendererSuite extends munit.FunSuite {

  private def entries(boards: (String, String)*): Vector[BoardMenuEntry] = boards.toVector.map { (id, title) =>
    BoardMenuEntry(1, "３ちゃんねる", BoardId.create(id).toOption.get, title)
  }

  private val MenuList =
    "<div class=\"bbsmenu\"><font size=\"2\">" +
      "<a href=\"https://www.3ch.io/\" target=\"_blank\">3chの入口</a><br/>" +
      "<a href=\"https://www.3ch.io/html/guide/\" target=\"_blank\">3ch総合案内</a><br/>" +
      "<a href=\"https://wiki.3chbbs.com/\" target=\"_blank\">3ch Wiki</a><br/><br/><br/><b>３ちゃんねる</b><br/>\n" +
      "<a href=\"https://www.3ch.io/sample/\">日本語 &amp; 案内</a><br/>\n" +
      "<a href=\"https://www.3ch.io/sample2/\">次の板</a><br/>\n" +
      "<br/><br/><b>他のサイト</b><br/><br/>更新日 2026/10/5</font></div>"

  test("respondはBBSMENUを静的HTMLのShift_JISバイト列にし、Content-LengthとContent-Typeを付ける") {
    val view = BbsMenuView(entries("sample" -> "日本語 & 案内", "sample2" -> "次の板"), "2026/10/5")
    val res = MonazillaRenderer.respond(
      view,
      modified = new js.Date(1700000000000d),
      extra = Seq("max-age" -> "60", "s-maxage" -> "60")
    ).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 200)
      assert(body.containsSlice(sjisBytes(MenuList)))
      assertEquals(header(res, "content-type"), Option("text/html;charset=Shift_JIS"))
      assertEquals(header(res, "content-length"), Option(body.length.toString))
      assertEquals(header(res, "max-age"), Option("60"))
      assertEquals(header(res, "s-maxage"), Option("60"))
      assertEquals(header(res, "cache-control"), None)
      assertEquals(header(res, "last-modified"), None)
    }
  }

  test("BBSMENUを専ブラと同じ正規表現で読むと、見出しと板リンクが従来と同じ並びで取れる") {
    val boards = entries("sample" -> "日本語 & 案内", "sample2" -> "次の板")
    val res = MonazillaRenderer.respond(BbsMenuView(boards, "2026/10/5")).asInstanceOf[js.Dynamic]
    sjisText(res).map { html =>
      val tokens = new js.RegExp("<b>([^<]*)</b><br/>|<a href=\"([^\"]*)\"[^>]*>([^<]*)</a><br/>", "gi")
      val parsed = Iterator.continually(tokens.exec(html)).takeWhile(_ != null).map { m =>
        m(1).toOption.map(h => s"[$h]").getOrElse(s"${m(2).get} ${m(3).get}")
      }.toList
      assertEquals(
        parsed,
        List(
          "https://www.3ch.io/ 3chの入口",
          "https://www.3ch.io/html/guide/ 3ch総合案内",
          "https://wiki.3chbbs.com/ 3ch Wiki",
          "[３ちゃんねる]",
          "https://www.3ch.io/sample/ 日本語 &amp; 案内",
          "https://www.3ch.io/sample2/ 次の板",
          "[他のサイト]"
        )
      )
      // 一覧の外側は空の枠だけで、左メニューとフッターのリンクはislandのpropsにデータとして入れる
      val outside = html.replace(html.substring(html.indexOf("<div class=\"bbsmenu\">"), html.indexOf("</font></div>")), "")
      assert(!outside.contains("<a ") && !outside.contains("<b>"), outside)
      assert(outside.contains("&quot;url&quot;:&quot;/sample/&quot;"), outside)
      List("path", "side", "footer").foreach(frame =>
        assert(s"<div id=\"bbsmenu-$frame\"[^>]*></div>".r.findFirstIn(outside).isDefined, frame)
      )
      assert(!html.toLowerCase.contains("<!doctype"))
    }
  }

  test("respondはDOCTYPEと通常画面のシェル・クライアントスクリプトを付けない") {
    val res = MonazillaRenderer.respond(<.main("日本語 <&>")).asInstanceOf[js.Dynamic]
    sjisText(res).map { html =>
      assertEquals(html, "<main>日本語 &lt;&amp;&gt;</main>")
    }
  }

  test("respondはUTF-8を指定されたらUTF-8のバイト列とContent-Typeで返す") {
    val res =
      MonazillaRenderer.respond(<.main("本文"), encoding = "UTF-8", extra = Seq("X-Threadkey" -> "1700000000")).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(body, utf8Bytes("<main>本文</main>"))
      assertEquals(header(res, "content-type"), Option("text/html;charset=UTF-8"))
      assertEquals(header(res, "content-length"), Option(body.length.toString))
      assertEquals(header(res, "x-threadkey"), Option("1700000000"))
    }
  }

  test("respondHtmlは専ブラ向けの生HTMLとShift_JISバイト列を保持する") {
    val html =
      "<HTML><HEAD><TITLE>日本語</TITLE></HEAD><BODY><!-- 2ch_X:error --><font size=+1 color=#FF0000><b>ERROR: 本文がありません！</b></font>\r\n</BODY></HTML>"
    val res = MonazillaRenderer.respondHtml(html, extra = Seq("Cache-Control" -> "no-store", "X-Resnum" -> "1")).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 200)
      assertEquals(body, sjisBytes(html))
      assertEquals(header(res, "content-type"), Option("text/html;charset=Shift_JIS"))
      assertEquals(header(res, "content-length"), Option(body.length.toString))
      assertEquals(header(res, "cache-control"), Option("no-store"))
      assertEquals(header(res, "x-resnum"), Option("1"))
      assertEquals(header(res, "last-modified"), None)
      assertEquals(header(res, "accept-ranges"), None)
    }
  }

  test("respondHtmlはUTF-8の投稿応答を通常画面のシェルを付けずに返す") {
    val html =
      "<html><head><meta content=5;URL=/test/read.cgi/sample/1700000000/  http-equiv=refresh></head><body><!-- 2ch_X:true -->書きこみました。</body></html>"
    val res = MonazillaRenderer.respondHtml(html, encoding = "UTF-8", extra = Seq("X-Threadkey" -> "1700000000")).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 200)
      assertEquals(body, utf8Bytes(html))
      assertEquals(header(res, "content-type"), Option("text/html;charset=UTF-8"))
      assertEquals(header(res, "content-length"), Option(body.length.toString))
      assertEquals(header(res, "x-threadkey"), Option("1700000000"))
    }
  }

  test("respondHtmlは条件付き304応答とLast-Modifiedを保持する") {
    val modified = new js.Date(1700000000000d)
    val res = MonazillaRenderer.respondHtml("<html>本文</html>", modified = modified, since = modified.toUTCString()).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 304)
      assertEquals(body, List.empty[Int])
      assertEquals(header(res, "last-modified"), Option(modified.toUTCString()))
      assertEquals(header(res, "content-type"), None)
    }
  }

  test("respondはViewでもIf-Modified-Since以前なら304を返す") {
    val modified = new js.Date(1700000000000d)
    val res = MonazillaRenderer.respond(
      BbsMenuView(Vector.empty, "x"),
      modified = modified,
      since = modified.toUTCString()
    ).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 304)
      assertEquals(body, List.empty[Int])
      assertEquals(header(res, "last-modified"), Option(modified.toUTCString()))
    }
  }

  test("BBSMENUは板が無くても骨組み（見出し・更新日）を出力する") {
    val res = MonazillaRenderer.respond(BbsMenuView(Vector.empty, "2026/10/5")).asInstanceOf[js.Dynamic]
    sjisText(res).map { html =>
      assert(html.contains("3ch Wiki</a><br/><br/><br/><br/><br/><b>他のサイト</b><br/><br/>更新日 2026/10/5</font></div>"))
    }
  }

  test("BBSMENUは板名と更新日をエスケープする") {
    val res = MonazillaRenderer.respond(BbsMenuView(entries("sample" -> "<script>&</script>"), "<日付>")).asInstanceOf[js.Dynamic]
    sjisText(res).map { html =>
      assert(html.contains("<a href=\"https://www.3ch.io/sample/\">&lt;script&gt;&amp;&lt;/script&gt;</a>"))
      assert(html.contains("更新日 &lt;日付&gt;"))
      assert(!html.contains("<script>"))
    }
  }
}
