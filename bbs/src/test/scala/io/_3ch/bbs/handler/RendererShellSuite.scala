package io._3ch.bbs.handler

import io._3ch.bbs.Main
import io._3ch.bbs.handler.HandlerTestKit.*
import japgolly.scalajs.react.facade.React
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

@js.native
@JSImport("react-dom/server", "renderToStaticMarkup")
private object RenderShellMarkup extends js.Function1[React.Element, String] {
  def apply(element: React.Element): String = js.native
}

class RendererShellSuite extends munit.FunSuite {

  private val MenuHtml =
    "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\"/><title>BBS MENU for 3ch</title>" +
      "<script type=\"module\" src=\"/static/client.js\"></script></head>" +
      "<body text=\"#CC3300\" bgcolor=\"#FFFFFF\" link=\"#0000FF\" alink=\"#ff0000\" vlink=\"#660099\"><font size=\"2\">" +
      "<a href=\"https://www.3ch.io/\" target=\"_blank\">3chの入口</a><br/>" +
      "<a href=\"https://www.3ch.io/html/guide/\" target=\"_blank\">3ch総合案内</a><br/>" +
      "<a href=\"https://wiki.3chbbs.com/\" target=\"_blank\">3ch Wiki</a><br/><br/><br/><b>３ちゃんねる</b><br/>\n" +
      "<a href=\"https://www.3ch.io/sample/\">日本語 &amp; 案内</a><br/>\n" +
      "<a href=\"https://www.3ch.io/sample2/\">次の板</a><br/>\n" +
      "<br/><br/><b>他のサイト</b><br/><br/>更新日 2026/10/5</font></body></html>"

  test("BBSMENUは出力全体（バイト列・Content-Type・Content-Length・リンクと改行の構造）が固定されている") {
    val page = BbsMenuPage.render(Seq("sample" -> "日本語 & 案内", "sample2" -> "次の板"), "2026/10/5")
    val res = RendererShell.legacyReact(page, modified = new js.Date(1700000000000d), extra = Seq("max-age" -> "60", "s-maxage" -> "60")).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 200)
      assertEquals(body, sjisBytes(MenuHtml))
      assertEquals(body.length, 714)
      assertEquals(header(res, "content-type"), Option("text/html;charset=Shift_JIS"))
      assertEquals(header(res, "content-length"), Option("714"))
      assertEquals(header(res, "max-age"), Option("60"))
      assertEquals(header(res, "s-maxage"), Option("60"))
      assertEquals(header(res, "cache-control"), None)
      assertEquals(header(res, "last-modified"), None)
    }
  }

  test("BBSMENUは板が無くても骨組み（見出し・更新日）を出力する") {
    val res = RendererShell.legacyReact(BbsMenuPage.render(Nil, "2026/10/5")).asInstanceOf[js.Dynamic]
    sjisText(res).map { html =>
      assert(html.contains("<b>３ちゃんねる</b><br/>\n<br/><br/><b>他のサイト</b><br/><br/>更新日 2026/10/5</font></body></html>"))
    }
  }

  test("BBSMENUはIf-Modified-Since以前なら304でLast-Modifiedだけを返す") {
    val modified = new js.Date(1700000000000d)
    val res = RendererShell.legacyReact(BbsMenuPage.render(Nil, "x"), modified = modified, since = modified.toUTCString()).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 304)
      assertEquals(body, List.empty[Int])
      assertEquals(header(res, "last-modified"), Option(modified.toUTCString()))
    }
  }

  test("legacyHtmlは専ブラ向けの生HTMLとShift_JISバイト列を保持する") {
    val html = "<HTML><HEAD><TITLE>日本語</TITLE></HEAD><BODY><!-- 2ch_X:error --><font size=+1 color=#FF0000><b>ERROR: 本文がありません！</b></font>\r\n</BODY></HTML>"
    val res = RendererShell.legacyHtml(html, extra = Seq("Cache-Control" -> "no-store", "X-Resnum" -> "1")).asInstanceOf[js.Dynamic]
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

  test("legacyHtmlはUTF-8の投稿応答を新シェルを付けずに返す") {
    val html = "<html><head><meta content=5;URL=/test/read.cgi/sample/1700000000/  http-equiv=refresh></head><body><!-- 2ch_X:true -->書きこみました。</body></html>"
    val res = RendererShell.legacyHtml(html, encoding = "UTF-8", extra = Seq("X-Threadkey" -> "1700000000")).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 200)
      assertEquals(body, utf8Bytes(html))
      assertEquals(header(res, "content-type"), Option("text/html;charset=UTF-8"))
      assertEquals(header(res, "content-length"), Option(body.length.toString))
      assertEquals(header(res, "x-threadkey"), Option("1700000000"))
    }
  }

  test("legacyHtmlは条件付き304応答とLast-Modifiedを保持する") {
    val modified = new js.Date(1700000000000d)
    val res = RendererShell.legacyHtml("<html>本文</html>", modified = modified, since = modified.toUTCString()).asInstanceOf[js.Dynamic]
    bytes(res).map { body =>
      assertEquals(status(res), 304)
      assertEquals(body, List.empty[Int])
      assertEquals(header(res, "last-modified"), Option(modified.toUTCString()))
      assertEquals(header(res, "content-type"), None)
    }
  }

  test("renderShellは子要素を描画し、省略可能なタイトルをエスケープする") {
    val child = React.createElement("main", new js.Object(), "本文 <test>")
    val html = RenderShellMarkup(Main.renderShell(child, "題名 <&>", "/static/client.js"))
    assert(html.startsWith("<html lang=\"ja\">"))
    assert(html.contains("<meta charSet=\"UTF-8\"/>"))
    assert(html.contains("content=\"width=device-width, initial-scale=1.0\""))
    assert(html.contains("<title>題名 &lt;&amp;&gt;</title>"))
    assert(html.contains("<script type=\"module\" src=\"/static/client.js\"></script>"))
    assert(html.contains("<body><main>本文 &lt;test&gt;</main></body>"))
    assert(!html.contains("auth-modal"))
  }

  test("renderShellは認証を有効にした画面にだけ認証モーダルを置く") {
    val html = RenderShellMarkup(Main.renderShell("本文", js.undefined, "/static/client.js", true))
    assert(html.contains("<body>本文<honox-island"))
    assert(html.contains("component-name=\"/app/islands/auth-modal.tsx\""))
    assert(html.contains("<dialog"))
    assert(!html.contains("<iframe"))
  }

  test("renderShellはタイトル省略と開発用スクリプトを受け付ける") {
    val html = RenderShellMarkup(Main.renderShell("本文", js.undefined, "/app/client.ts"))
    assert(!html.contains("<title>"))
    assert(html.contains("src=\"/app/client.ts\""))
    assert(html.contains("<body>本文</body>"))
  }
}
