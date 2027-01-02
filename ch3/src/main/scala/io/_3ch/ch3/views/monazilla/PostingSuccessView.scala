package io._3ch.ch3.views.monazilla

import io._3ch.ch3.common.model.posting.PostForm
import japgolly.scalajs.react.vdom.html_<^.*

/** 書き込み完了画面。専ブラはこの画面から完了を判定するので文言と改行を変えない */
object PostingSuccessView {
  import LegacyHtml.*

  /** charset は応答の文字コード名（Shift_JIS か UTF-8） */
  def apply(form: PostForm, charset: String): VdomElement = {
    <.html(
      ^.lang := "ja",
      <.head(
        <.titleTag("書きこみました。"),
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := ("text/html; charset=" + charset)),
        <.meta(^.contentAttr := ("5;URL=/test/read.cgi/" + form.bbs + "/" + form.key + "/"), ^.httpEquiv := "refresh")
      ),
      <.body(
        raw(<.span, "<!-- 2ch_X:true -->"),
        "書きこみが終わりました。",
        <.br,
        <.br,
        "\n画面を切り替えるまでしばらくお待ち下さい。",
        <.br,
        <.br,
        <.br,
        <.br,
        <.br,
        <.br,
        <.br,
        <.center
      )
    )
  }
}
