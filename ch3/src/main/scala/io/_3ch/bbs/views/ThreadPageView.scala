package io._3ch.bbs.views

import io._3ch.bbs.views.components.layout.{FooterComponent, HeaderComponent}
import io._3ch.bbs.model.entity.BoardMenuEntry
import io._3ch.common.model.SubjectText
import io._3ch.common.model.posting.DatHtml
import io._3ch.bbs.views.components.subback.{PostingFormComponent, PostingFormProps}
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * スレッド表示用データ
  *
  * @param title スレッドタイトル
  * @param rows レス番号とdatの各欄
  * @param url 全レス表示URL
  * @param form 返信用フォームの設定
  * @param boardTitle パンくずの板名
  * @param first 先頭レスの本文
  * @param settings 右欄に表示する公開設定
  * @param menu 左メニューに出す板
  */
private[bbs] final case class ThreadPageProps(
    title: String,
    rows: Vector[(Int, Vector[String])],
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

  /** スレッド本文と返信フォーム */
  final val Component = ScalaFnComponent[ThreadPageProps] { props =>
    val replies = props.rows.map { case (number, fields) =>
      TagMod(
        <.dt(
          ^.id := number.toString,
          <.a(^.href := s"${props.url}$number", number.toString),
          " :",
          <.span(^.className := "name", html(s"<b>${fields(0)}</b>", props.url)),
          if fields(1).isEmpty then TagMod.empty else <.span(^.className := "mail", s"[${SubjectText.decode(fields(1))}]"),
          <.span(^.className := "date", html(fields(2), props.url))
        ),
        <.dd(^.className := "message", html(fields(3), props.url))
      )
    }
    val board = s"/${props.form.bbs.value}/"
    val last = props.rows.lastOption.fold(1)(_._1)
    val ranges = <.nav(
      ^.className := "bottommenu",
      <.a(^.href := board, "掲示板に戻る"),
      <.a(^.href := s"$board?type=feed", "フィード"),
      <.a(^.href := props.url, "全部"),
      <.a(^.href := s"${props.url}1-100", "1-100"),
      <.a(^.href := s"${props.url}l50", "最新50"),
      <.a(^.href := "#reply", "書き込む")
    )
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
          <.dl(^.className := "thread", replies.toTagMod),
          <.div(^.className := "newposts", <.a(^.href := s"${props.url}?from=$last#$last", "リロード")),
          ranges,
          <.div(^.id := "reply", PostingFormComponent.Component(props.form)),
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
            <.section(<.h2("■ スレッド"), ranges),
            <.section(<.a(^.href := s"${board}SETTING.TXT", "■ 板設定"))
          )
        )
      )
    )
  }
}
