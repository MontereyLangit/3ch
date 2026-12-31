package io._3ch.bbs.views

import io._3ch.bbs.views.components.layout.HeaderComponent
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
  */
private[bbs] final case class ThreadPageProps(title: String, rows: Vector[(Int, Vector[String])], url: String, form: PostingFormProps)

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

  // datをHTMLとして挿入せず、改行とレス参照だけを描画要素として組み立てる
  private def body(message: String, url: String): TagMod = {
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
          " ：",
          <.span(^.className := "text-green-800", author(fields(0))),
          " ：",
          fields(2)
        ),
        <.dd(^.className := "mb-5 ml-6 whitespace-pre-wrap wrap-anywhere", body(fields(3), props.url))
      )
    }
    <.div(
      ^.className := "board-ui min-h-screen bg-[#efefef] text-[#333] [--header-height:64px]",
      HeaderComponent.Component(),
      <.main(
        ^.className := "p-4",
        <.nav(
          ^.className := "flex gap-4 text-blue-700 underline",
          <.a(^.href := s"/${props.form.bbs.value}/", "掲示板に戻る"),
          <.a(^.href := props.url, "全部"),
          <.a(^.href := s"${props.url}l50", "最新50"),
          <.a(^.href := "#reply", "書き込む")
        ),
        <.h1(^.className := "my-4 text-xl font-bold text-red-700", props.title),
        <.dl(replies.toTagMod),
        <.div(^.id := "reply", PostingFormComponent.Component(props.form))
      )
    )
  }
}
