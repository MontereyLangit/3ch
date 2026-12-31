package io._3ch.bbs.views

import io._3ch.bbs.views.components.layout.{FooterComponent, HeaderComponent}
import io._3ch.common.model.SubjectText
import io._3ch.common.model.posting.SettingNote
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
  */
private[bbs] final case class ThreadPageProps(
    title: String,
    rows: Vector[(Int, Vector[String])],
    url: String,
    form: PostingFormProps,
    boardTitle: String,
    first: String,
    settings: List[String]
)

/**
  * read.cgiのスレッド画面
  */
private[bbs] object ThreadPageView {

  /** 本文中の >>n 形式のレス参照 */
  private val reference = ">>([1-9][0-9]{0,8})".r

  // datの名前欄は外側が太字で、主・表示ID等のマーカーだけを通常の太さに戻す
  // エスケープされた投稿者の入力はタグ判定の後でテキストとして描画する
  private def author(name: String): TagMod =
    name.split("</?b>", -1).toVector.zipWithIndex.map { case (part, index) =>
      val text = part.replace("&gt;", ">").replace("&lt;", "<").replace("&quot;", "\"").replace("&amp;", "&")
      if index % 2 == 0 then TagMod(<.b(text)) else TagMod(text)
    }.toTagMod

  // >>1の末尾に足した設定の変更内容だけを、区切り線と赤文字で描画する
  private def body(message: String, url: String): TagMod = {
    val (text, note) = SettingNote.split(message)
    if note.isEmpty then content(text, url)
    else TagMod(content(text, url), <.hr(), <.span(^.className := "text-[#f00]", content(SettingNote.text(note), url)))
  }

  // datをHTMLとして挿入せず、改行とレス参照だけを描画要素として組み立てる
  private def content(message: String, url: String): TagMod = {
    val value = message.replaceAll("(?i)<br */?>", "\n").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
    var start = 0
    val pieces = reference.findAllMatchIn(value).map { m =>
      val prefix = value.substring(start, m.start)
      start = m.end
      TagMod(prefix, <.a(^.href := s"$url#${m.group(1)}", ^.className := "text-blue-700 underline", m.matched))
    }.toVector
    TagMod(pieces.toTagMod, value.substring(start))
  }

  /** スレッド本文と返信フォーム */
  final val Component = ScalaFnComponent[ThreadPageProps] { props =>
    val replies = props.rows.map { case (number, fields) =>
      TagMod(
        <.dt(
          ^.id := number.toString,
          <.a(^.href := s"${props.url}$number", number.toString),
          " :",
          <.span(^.className := "name", author(fields(0))),
          if fields(1).isEmpty then TagMod.empty else <.span(^.className := "mail", s"[${SubjectText.decode(fields(1))}]"),
          <.span(^.className := "date", fields(2))
        ),
        <.dd(^.className := "message", body(fields(3), props.url))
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
      HeaderComponent.Component(),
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
                <.div(^.className := "whitespace-pre-wrap", body(props.first, props.url))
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
