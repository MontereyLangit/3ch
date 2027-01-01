package io._3ch.bbs.views

import io._3ch.bbs.views.components.layout.{FooterComponent, HeaderComponent}
import io._3ch.bbs.generated.IslandComponents
import io._3ch.bbs.model.entity.BoardMenuEntry
import io._3ch.common.islands.{ThreadLinkProps, ThreadViewProps}
import io._3ch.common.model.SubjectText
import io._3ch.common.model.posting.DatHtml
import io._3ch.bbs.views.components.subback.{PostingFormComponent, PostingFormProps}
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
private[bbs] final case class ThreadPageProps(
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
private[bbs] object ThreadPageView {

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
      board -> "掲示板に戻る",
      s"$board?type=feed" -> "フィード",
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
      ^.className := "board-ui public-ui read-page",
      HeaderComponent.Component(props.menu),
      <.div(
        ^.className := "board-layout",
        <.main(
          ^.className := "board-main",
          <.nav(
            ^.className := "topmenu",
            <.a(^.href := "/", "３ちゃんねる"),
            "＞",
            <.a(^.href := "/bbsmenu.html", "BBS"),
            "＞",
            <.a(^.href := board, props.boardTitle)
          ),
          <.hr(^.className := "topmenu-sep"),
          <.h1(^.className := "title", SubjectText.decode(props.title)),
          IslandComponents.ThreadViewJs(threadView),
          FooterComponent.Component()
        ),
        <.aside(
          ^.className := "side-panel",
          <.div(
            ^.className := "side-inner",
            <.section(
              <.details(
                <.summary("■ >>1"),
                <.div(^.className := "whitespace-pre-wrap", html(props.first, props.url))
              )
            ),
            <.section(
              <.details(
                ^.open := true,
                <.summary("■ スレ設定"),
                <.div(^.className := "whitespace-pre-wrap", props.settings.mkString("\n"))
              )
            ),
            <.section(
              <.h2("■ スレッド"),
              <.nav(^.className := "bottommenu", pageLinks.map((href, label) => <.a(^.href := href, label)).toTagMod)
            ),
            <.section(<.a(^.href := s"${board}SETTING.TXT", "■ 板設定"))
          )
        )
      )
    )
  }
}
