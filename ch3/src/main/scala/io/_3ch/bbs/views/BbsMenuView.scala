package io._3ch.bbs.views

import io._3ch.bbs.model.entity.BoardMenuEntry
import io._3ch.bbs.generated.IslandComponents
import io._3ch.bbs.views.monazilla.LegacyHtml
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js

/**
  * 板一覧（BBSMENU）画面
  *
  * Webと専ブラで共有
  * 専ブラが読み取るため、カテゴリ見出しと板リンクの並びや改行は変更しないこと
  * Webブラウザでは、body先頭のislandが一覧を読み取ってTailwindの画面に置換
  * スクリプトが無効な環境でも一覧を利用可能
  */
object BbsMenuView {
  import LegacyHtml.*

  /**
    * islandをhydrateするクライアントスクリプトのパス
    *
    * Viteが出力する固定名
    * スタイルシートはislandが読み込む
    */
  val ScriptSrc = "/static/client.js"

  /**
    * 板一覧のHTMLを生成します
    *
    * @param boards 板IDと表示名の一覧
    * @param updated 表示用に整形済みの更新日時
    * @return 板一覧のHTML要素
    */
  def apply(boards: Seq[(String, String)], updated: String): VdomElement =
    render(Seq("３ちゃんねる" -> boards), updated)

  /**
    * カテゴリと板を掲載順に描画します
    *
    * @param rows カテゴリ順・板順に並んだ掲載対象の板
    * @param generated 表示用に整形した生成日時
    * @return 板一覧のHTML要素
    */
  def categorized(rows: Vector[BoardMenuEntry], generated: String): VdomElement = {
    val groups = rows.groupBy(_.categoryId)
    val categories = rows.distinctBy(_.categoryId).map { row =>
      row.categoryName -> groups(row.categoryId).map(board => board.boardId.value -> board.title)
    }
    render(categories, generated)
  }

  private def render(categories: Seq[(String, Seq[(String, String)])], updated: String): VdomElement = {
    val entries = categories.map { case (category, boards) =>
      val links = boards.map { case (board, title) =>
        TagMod(<.a(^.href := s"https://www.3ch.io/$board/", title), <.br, "\n")
      }
      TagMod(<.b(category), <.br, "\n", links.toTagMod)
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
