package io._3ch.bbs.views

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

/** read.cgi スレッド画面 */
private[bbs] object ThreadPageView {
  private val reference = ">>([1-9][0-9]{0,8})".r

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
          <.b(^.className := "text-green-800", fields(0)),
          " ：",
          fields(2)
        ),
        <.dd(^.className := "mb-5 ml-6 whitespace-pre-wrap wrap-anywhere", body(fields(3), props.url))
      )
    }
    <.div(
      ^.className := "min-h-screen bg-[#efefef] p-4 text-[#333]",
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
  }
}
