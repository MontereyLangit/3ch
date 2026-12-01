package io._3ch.bbs.views

import io._3ch.bbs.generated.IslandComponents
import io._3ch.bbs.views.monazilla.LegacyHtml
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js

/**
 * Web と専ブラが共有する板一覧。専ブラが読み取るカテゴリ見出しと板リンクの並びや改行は変えない。
 * Web ブラウザでは body 先頭の island が一覧を読み取って Tailwind の画面に置き換える（スクリプトが無くても一覧は使える）
 */
object BbsMenuView {
  import LegacyHtml.*

  /** island を hydrate するクライアント（Vite が出力する固定名）。スタイルシートは island が読み込む */
  val ScriptSrc = "/static/client.js"

  /** boards は (板名, 表示名) の並び。updated は表示用に整形済みの更新日 */
  def apply(boards: Seq[(String, String)], updated: String): VdomElement = {
    val entries = boards.map { case (board, title) =>
      TagMod(<.a(^.href := s"https://www.3ch.io/$board/", title), <.br, "\n")
    }
    <.html(
      <.head(
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := "text/html; charset=Shift_JIS"),
        <.titleTag("BBS MENU for 3ch"),
        <.meta(^.name := "viewport", ^.contentAttr := "width=device-width, initial-scale=1"),
        <.script(^.`type` := "module", ^.src := ScriptSrc)
      ),
      <.body(
        ^.text := "#CC3300",
        ^.bgcolor := "#FFFFFF",
        ^.link := "#0000FF",
        ^.alink := "#ff0000",
        ^.vlink := "#660099",
        VdomElement(IslandComponents.BbsMenuJs(new js.Object).rawElement),
        <.font(
          ^.sizeAttr := "2",
          <.a(^.href := "https://www.3ch.io/", ^.target := "_blank", "3chの入口"),
          <.br,
          <.a(^.href := "https://www.3ch.io/html/guide/", ^.target := "_blank", "3ch総合案内"),
          <.br,
          <.a(^.href := "https://wiki.3chbbs.com/", ^.target := "_blank", "3ch Wiki"),
          <.br,
          <.br,
          <.br,
          <.b("３ちゃんねる"),
          <.br,
          "\n",
          entries.toTagMod,
          <.br,
          <.br,
          <.b("他のサイト"),
          <.br,
          <.br,
          s"更新日 $updated"
        )
      )
    )
  }
}
