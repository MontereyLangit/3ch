package io._3ch.bbs.views.monazilla

import japgolly.scalajs.react.vdom.html_<^.*

/** 専ブラ向けの板一覧。カテゴリ見出しと板リンクの並びや改行は専ブラが読み取るので変えない */
object BbsMenuView {
  import LegacyHtml.*

  private def external(href: String, label: String): VdomElement = <.a(^.href := href, ^.target := "_blank", label)

  /** boards は (板名, 表示名) の並び。updated は表示用に整形済みの更新日 */
  def apply(boards: Seq[(String, String)], updated: String): VdomElement = {
    val entries = boards.map { case (board, title) =>
      TagMod(<.a(^.href := s"https://www.3ch.io/$board/", title), <.br, "\n")
    }
    <.html(
      <.head(
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := "text/html; charset=Shift_JIS"),
        <.titleTag("BBS MENU for 3ch")
      ),
      <.body(text := "#CC3300", bgcolor := "#FFFFFF", link := "#0000FF", alink := "#ff0000", vlink := "#660099",
        font(size := "2",
          external("https://www.3ch.io/", "3chの入口"), <.br,
          external("https://www.3ch.io/html/guide/", "3ch総合案内"), <.br,
          external("https://wiki.3chbbs.com/", "3ch Wiki"), <.br,
          <.br, <.br, <.b("３ちゃんねる"), <.br, "\n",
          entries.toTagMod,
          <.br, <.br, <.b("他のサイト"), <.br,
          <.br, s"更新日 $updated"
        )
      )
    )
  }
}
