package io._3ch.bbs.rendering

import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.Responses
import japgolly.scalajs.react.facade.React
import japgolly.scalajs.react.vdom.html_<^.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

@js.native
@JSImport("react-dom/server", "renderToStaticMarkup")
private object renderToStaticMarkup extends js.Function1[React.Element, String] {
  def apply(element: React.Element): String = js.native
}

/**
 * 専ブラ向けの静的 HTML 応答を作る。通常画面の hx4s レンダリング（レイアウト・hydration）は通さない。
 * 文字コードの選択、追加ヘッダー、条件付き応答（304）は Responses.plain に任せる
 */
object MonazillaRenderer {

  /** View を静的 HTML にして返す。DOCTYPE は付けない */
  def respond(
      view: VdomElement,
      encoding: String = "Shift_JIS",
      modified: js.Date = new js.Date(),
      since: String = "",
      extra: Seq[(String, String)] = Nil
  ): Response = respondHtml(markup(view.rawElement), encoding, modified, since, extra)

  /** 完成済みの HTML のタグとコメントを変えずに応答する */
  def respondHtml(
      html: String,
      encoding: String = "Shift_JIS",
      modified: js.Date = new js.Date(),
      since: String = "",
      extra: Seq[(String, String)] = Nil
  ): Response = Responses.plain(html, "html", encoding, modified = modified, since = since, extra = extra)

  /** React 要素を静的 HTML の文字列にする */
  def markup(element: React.Element): String = renderToStaticMarkup(element)
}
