package io._3ch.bbs.views.monazilla

import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 専ブラの書き込み確認画面
  *
  * 専ブラは元の投稿に確認用のhidden値を加えて再送する
  */
object PostingConfirmationView {

  /**
    * 書き込み確認画面を生成します
    *
    * @param proof 確認用の値
    * @param charset 応答の文字コード名
    * @return 画面
    */
  def apply(proof: String, charset: String): VdomElement =
    <.html(
      <.head(<.titleTag("書き込み確認"), <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := ("text/html; charset=" + charset))),
      <.body(
        LegacyHtml.raw(<.span, "<!-- 2ch_X:cookie -->"),
        <.p("書き込みのために専用ブラウザのセッションを発行します。同意する場合は再送してください。"),
        <.form(
          ^.method := "post",
          ^.action := "/test/bbs.cgi",
          <.input(^.`type` := "hidden", ^.name := "_confirm", ^.value := proof)
        )
      )
    )
}
