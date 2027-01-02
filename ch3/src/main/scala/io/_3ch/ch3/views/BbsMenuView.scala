package io._3ch.ch3.views

import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.MonazillaRenderer
import io._3ch.ch3.views.components.layout.{FooterComponent, HeaderComponent, Layout}
import io._3ch.ch3.views.monazilla.LegacyHtml
import io._3ch.ch3.common.components.BreadcrumbComponent
import io._3ch.ch3.common.islands.{BbsMenuFrame, BbsMenuProps}
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 板一覧（BBSMENU）画面
  *
  * Webと専ブラで共有
  * 専ブラが読み取るため、.bbsmenuの中のカテゴリ見出しと板リンクの並びや改行は変更しないこと
  * .bbsmenuの外側は空の枠だけを出し、専ブラが板と取り違えるリンクを含めない
  * 枠の中身はislandがブラウザで描画し、スクリプトが無効な環境でも板の一覧は利用可能
  */
object BbsMenuView {
  import LegacyHtml.*

  /**
    * islandをhydrateするクライアントスクリプトのパス
    *
    * Viteが出力する固定名
    */
  val ScriptSrc = "/static/client.js"

  /** 公開画面で共通のスタイルシートのパス */
  val StylesheetHref = "/static/assets/client.css"

  /**
    * カテゴリと板を掲載順に描画します
    *
    * @param rows カテゴリ順・板順に並んだ掲載対象の板
    * @param updated 表示用に整形済みの更新日時
    * @return 板一覧のHTML要素
    */
  def apply(rows: Vector[BoardMenuEntry], updated: String): VdomElement = {
    val groups = rows.groupBy(_.categoryId)
    val entries = rows.distinctBy(_.categoryId).map { category =>
      val links = groups(category.categoryId).map { board =>
        TagMod(<.a(^.href := s"https://www.3ch.io/${board.boardId.value}/", board.title), <.br, "\n")
      }
      TagMod(<.b(category.categoryName), <.br, "\n", links.toTagMod)
    }
    val props = new BbsMenuProps {
      val header = HeaderComponent.islandProps(rows)
      val footerHtml = MonazillaRenderer.markup(FooterComponent.Component().rawElement)
    }
    <.html(
      <.head(
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := "text/html; charset=Shift_JIS"),
        <.titleTag("BBS MENU for 3ch"),
        <.meta(^.name := "viewport", ^.contentAttr := "width=device-width, initial-scale=1"),
        <.link(^.rel := "stylesheet", ^.href := StylesheetHref),
        <.script(^.`type` := "module", ^.src := ScriptSrc)
      ),
      <.body(
        ^.className := Layout.BodyClass,
        ^.text := "#CC3300",
        ^.bgcolor := "#FFFFFF",
        ^.link := "#0000FF",
        ^.alink := "#ff0000",
        ^.vlink := "#660099",
        <.div(
          ^.className := s"${Layout.PageClass} ${Layout.TextClass}",
          VdomElement(IslandComponents.BbsMenuJs(props).rawElement),
          <.div(
            ^.className := Layout.ColumnsClass,
            <.main(
              ^.className := Layout.MainClass,
              <.div(^.id := BbsMenuFrame.Path, ^.className := s"${BreadcrumbComponent.Class} text-[16px]"),
              <.hr(^.className := s"mt-0.5 ${Layout.SeparatorClass}"),
              <.h1(^.className := Layout.TitleClass, "BBS MENU for 3ch"),
              <.div(
                ^.className := "bbsmenu",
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
                  entries.toTagMod,
                  <.br,
                  <.br,
                  <.b("他のサイト"),
                  <.br,
                  <.br,
                  s"更新日 $updated"
                )
              ),
              <.div(^.id := BbsMenuFrame.Footer)
            ),
            <.aside(
              ^.className := Layout.SidePanelClass,
              ^.aria.label := "右サイドバー",
              <.div(^.id := BbsMenuFrame.Side, ^.className := Layout.SideInnerClass)
            )
          )
        )
      )
    )
  }
}
