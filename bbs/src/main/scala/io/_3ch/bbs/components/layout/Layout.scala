package io._3ch.bbs.components.layout

import io._3ch.bbs.generated.IslandComponents
import japgolly.scalajs.react.facade.React

import scala.scalajs.js

/**
 * 通常画面のレイアウト
 *
 * UTF-8 の通常画面の React シェル
 * 専ブラ向けの画面は rendering.MonazillaRenderer の担当
 */
object Layout {
  private def clientScript(src: String): React.Element = {
    React.createElement("script", js.Dictionary("type" -> "module", "src" -> src).asInstanceOf[js.Object])
  }

  /**
   * UTF-8 の通常画面を組み立てます
   *
   * 認証モーダルの配置は認証を有効にした画面のみ
   *
   * @param children body に置く子要素
   * @param title ページタイトル（未指定なら title 要素なし）
   * @param clientScriptSrc クライアント JS の URL
   * @param authModal 認証モーダルを置くかどうか
   * @return html 要素
   */
  def render(children: js.Any, title: js.UndefOr[String], clientScriptSrc: String, authModal: Boolean = false): React.Element = {
    val meta = React.createElement("meta", js.Dictionary("charSet" -> "UTF-8").asInstanceOf[js.Object])
    val viewport = React.createElement(
      "meta",
      js.Dictionary("name" -> "viewport", "content" -> "width=device-width, initial-scale=1.0").asInstanceOf[js.Object]
    )
    val script = clientScript(clientScriptSrc)
    val headChildren: Seq[React.Node] =
      Seq[React.Node](
        meta.asInstanceOf[React.Node],
        viewport.asInstanceOf[React.Node],
        React.createElement(
          "link",
          js.Dictionary("rel" -> "stylesheet", "href" -> "/static/assets/client.css").asInstanceOf[js.Object]
        ).asInstanceOf[React.Node],
        script.asInstanceOf[React.Node]
      ) ++
        title.toOption.map(t => React.createElement("title", new js.Object(), t).asInstanceOf[React.Node]).toList

    val head = React.createElement("head", new js.Object(), headChildren*)
    val modal = if (authModal) Seq(IslandComponents.AuthModalJs(new js.Object).rawElement.asInstanceOf[React.Node]) else Nil
    val body = React.createElement("body", new js.Object(), (children.asInstanceOf[React.Node] +: modal)*)
    React.createElement(
      "html",
      js.Dictionary("lang" -> "ja").asInstanceOf[js.Object],
      head.asInstanceOf[React.Node],
      body.asInstanceOf[React.Node]
    )
  }
}
