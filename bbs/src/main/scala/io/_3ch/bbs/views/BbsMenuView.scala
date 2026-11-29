package io._3ch.bbs.views

import io._3ch.bbs.views.monazilla.LegacyHtml
import japgolly.scalajs.react.vdom.html_<^.*

/**
 * Web と専ブラが共有する板一覧。専ブラが読み取るカテゴリ見出しと板リンクの並びや改行は変えない。
 * Web ブラウザは head のスタイルシートとスクリプトで見た目と操作を足す（スクリプトが無くても一覧は使える）
 */
object BbsMenuView {
  import LegacyHtml.*

  // React 19 の静的出力は viewport の meta を head の先頭に寄せる（文字コードの meta は 1024 バイト以内に残る）
  /** BBSMENU 専用の CSS と JS（Vite が出力する固定名。Workers Static Assets が ETag で再検証する） */
  val StylesheetHref = "/static/assets/bbsmenu.css"
  val ScriptSrc = "/static/bbsmenu.js"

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
        <.link(^.rel := "stylesheet", ^.href := StylesheetHref),
        <.script(^.`type` := "module", ^.src := ScriptSrc)
      ),
      <.body(^.text := "#CC3300", ^.bgcolor := "#FFFFFF", ^.link := "#0000FF", ^.alink := "#ff0000", ^.vlink := "#660099",
        <.font(^.sizeAttr := "2",
          <.a(^.href := "https://www.3ch.io/", ^.target := "_blank", "3chの入口"), <.br,
          <.a(^.href := "https://www.3ch.io/html/guide/", ^.target := "_blank", "3ch総合案内"), <.br,
          <.a(^.href := "https://wiki.3chbbs.com/", ^.target := "_blank", "3ch Wiki"), <.br,
          <.br, <.br, <.b("３ちゃんねる"), <.br, "\n",
          entries.toTagMod,
          <.br, <.br, <.b("他のサイト"), <.br,
          <.br, s"更新日 $updated"
        )
      )
    )
  }
}
