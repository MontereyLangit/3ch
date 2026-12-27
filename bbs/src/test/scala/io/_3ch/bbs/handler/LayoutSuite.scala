package io._3ch.bbs.handler

import io._3ch.bbs.Main
import japgolly.scalajs.react.facade.React
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

@js.native
@JSImport("react-dom/server", "renderToStaticMarkup")
private object RenderLayoutMarkup extends js.Function1[React.Element, String] {
  def apply(element: React.Element): String = js.native
}

class LayoutSuite extends munit.FunSuite {

  test("renderLayoutは子要素を描画し、省略可能なタイトルをエスケープする") {
    val child = React.createElement("main", new js.Object(), "本文 <test>")
    val html = RenderLayoutMarkup(Main.renderLayout(child, "題名 <&>", "/static/client.js"))
    assert(html.startsWith("<html lang=\"ja\">"))
    assert(html.contains("<meta charSet=\"UTF-8\"/>"))
    assert(html.contains("content=\"width=device-width, initial-scale=1.0\""))
    assert(html.contains("<title>題名 &lt;&amp;&gt;</title>"))
    assert(html.contains("<script type=\"module\" src=\"/static/client.js\"></script>"))
    assert(html.contains("<body><main>本文 &lt;test&gt;</main></body>"))
    assert(!html.contains("auth-modal"))
  }

  test("renderLayoutは認証を有効にした画面にだけ認証モーダルを置く") {
    val html = RenderLayoutMarkup(Main.renderLayout("本文", js.undefined, "/static/client.js", true))
    assert(html.contains("<body>本文<honox-island"))
    assert(html.contains("component-name=\"/app/islands/auth-modal.tsx\""))
    assert(html.contains("<dialog"))
    assert(!html.contains("<iframe"))
  }

  test("renderLayoutはタイトル省略と開発用スクリプトを受け付ける") {
    val html = RenderLayoutMarkup(Main.renderLayout("本文", js.undefined, "/app/client.ts"))
    assert(!html.contains("<title>"))
    assert(html.contains("src=\"/app/client.ts\""))
    assert(html.contains("<body>本文</body>"))
  }
}
