package io._3ch.bbs.views.monazilla

import japgolly.scalajs.react.vdom.html_<^.*

/**
  * AS番号と地域が表示されるスレに書き込む前の確認画面
  *
  * 題名、ul、body直下のbは、Webの書き込みフォーム（PostingResponse）が読み取る
  */
object IdentityDisclosureView {

  /**
    * 確認画面を生成します
    *
    * @param charset 応答の文字コード名
    * @return 画面
    */
  def apply(charset: String): VdomElement =
    <.html(
      <.head(
        <.titleTag("■ 書き込み確認 ■"),
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := ("text/html; charset=" + charset))
      ),
      <.body(
        LegacyHtml.raw(<.span, "<!-- 2ch_X:cookie -->"),
        <.ul("このスレッドはスレ主の設定により、書き込むとあなたの接続元のAS番号（回線事業者）と地域（都道府県など）が名前欄に表示されます。"),
        <.b("表示されることを承諾する場合だけ、もう一度書き込んでください。"),
        <.form(^.method := "post", ^.action := "/test/bbs.cgi")
      )
    )
}
