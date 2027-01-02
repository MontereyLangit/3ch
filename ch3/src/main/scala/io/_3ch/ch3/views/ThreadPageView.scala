package io._3ch.ch3.views

import io._3ch.ch3.views.components.layout.{FooterComponent, HeaderComponent, Layout}
import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.common.components.{BreadcrumbComponent, SidebarStyles}
import io._3ch.ch3.common.islands.{ThreadLinkProps, ThreadViewProps}
import io._3ch.ch3.common.model.SubjectText
import io._3ch.ch3.common.model.posting.DatHtml
import io._3ch.ch3.views.components.subback.{PostingFormComponent, PostingFormProps}
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * スレッド表示用データ
  *
  * @param title スレッドタイトル
  * @param dat 表示する範囲のdatの行
  * @param firstNumber 表示する最初のレス番号
  * @param follows 末尾までの表示かどうか
  * @param url 全レス表示URL
  * @param form 返信用フォームの設定
  * @param boardTitle パンくずの板名
  * @param first 先頭レスの本文
  * @param settings 右欄に表示する公開設定
  * @param menu 左メニューに出す板
  */
private[ch3] final case class ThreadPageProps(
    title: String,
    dat: String,
    firstNumber: Int,
    follows: Boolean,
    url: String,
    form: PostingFormProps,
    boardTitle: String,
    first: String,
    settings: List[String],
    menu: Vector[BoardMenuEntry]
)

/**
  * read.cgiのスレッド画面
  */
private[ch3] object ThreadPageView {

  /** datの欄のタグをHTMLとして描画する */
  private def html(value: String, url: String): TagMod = ^.dangerouslySetInnerHtml := DatHtml.render(value, url)

  private def linkProps(links: List[(String, String)]): js.Array[ThreadLinkProps] = links.map { (target, text) =>
    new ThreadLinkProps {
      val href = target
      val label = text
    }
  }.toJSArray

  /** スレッド本文と返信フォーム */
  final val Component = ScalaFnComponent[ThreadPageProps] { props =>
    val board = s"/${props.form.bbs.value}/"
    val pageLinks = List(
      s"${board}subback/" -> "掲示板に戻る",
      board -> "フィード",
      props.url -> "全部",
      s"${props.url}1-100" -> "1-100",
      s"${props.url}l50" -> "最新50",
      "#reply" -> "書き込む"
    )
    val threadView = new ThreadViewProps {
      val title = SubjectText.decode(props.title)
      val url = props.url
      val dat = props.dat
      val first = props.firstNumber
      val follows = props.follows
      val links = ThreadPageView.linkProps(pageLinks)
      val postingForm = PostingFormComponent.islandProps(props.form)
    }
    <.div(
      ^.className := s"${Layout.PageClass} ${Layout.TextClass}",
      HeaderComponent.Component(props.menu),
      <.div(
        ^.className := Layout.ColumnsClass,
        <.main(
          ^.className := Layout.MainClass,
          BreadcrumbComponent.Component(BreadcrumbComponent.Props(board, props.boardTitle, "text-[16px]")),
          <.hr(^.className := s"mt-0.5 ${Layout.SeparatorClass}"),
          <.h1(^.className := s"title ${Layout.TitleClass}", SubjectText.decode(props.title)),
          IslandComponents.ThreadViewJs(threadView),
          FooterComponent.Component()
        ),
        <.aside(
          ^.className := Layout.SidePanelClass,
          <.div(
            ^.className := Layout.SideInnerClass,
            <.section(
              ^.className := SidebarStyles.SectionClass,
              <.details(
                <.summary("■ >>1"),
                <.div(^.className := "whitespace-pre-wrap", html(props.first, props.url))
              )
            ),
            <.section(
              ^.className := SidebarStyles.SectionClass,
              <.details(
                ^.open := true,
                <.summary("■ スレ設定"),
                <.div(^.className := "whitespace-pre-wrap", props.settings.mkString("\n"))
              )
            ),
            <.section(
              ^.className := SidebarStyles.SectionClass,
              <.h2(^.className := SidebarStyles.HeadingClass, "■ スレッド"),
              <.nav(^.className := "flex flex-wrap gap-x-3.5 gap-y-1", pageLinks.map((href, label) => <.a(^.href := href, label)).toTagMod)
            ),
            <.section(^.className := SidebarStyles.SectionClass, <.a(^.href := s"${board}SETTING.TXT", "■ 板設定"))
          )
        )
      )
    )
  }
}
