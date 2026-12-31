package io._3ch.bbs.views.monazilla

import io._3ch.common.model.identity.ShikibetsuMode
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 地域やAS番号が表示されるスレに書き込む前の確認画面
  *
  * 題名、ul、body直下のbは、Webの書き込みフォーム（PostingResponse）が読み取る
  */
object IdentityDisclosureView {

  /**
    * 確認画面を生成します
    *
    * @param mode スレで使う識別子の表示方式
    * @param charset 応答の文字コード名
    * @return 画面
    */
  def apply(mode: ShikibetsuMode, charset: String): VdomElement =
    <.html(
      <.head(
        <.titleTag("■ 書き込み確認 ■"),
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := ("text/html; charset=" + charset))
      ),
      <.body(
        LegacyHtml.raw(<.span, "<!-- 2ch_X:cookie -->"),
        <.ul(s"このスレッドはスレ主の設定により、書き込むとあなたの${exposed(mode)}が名前欄に表示されます。"),
        <.b("表示されることを承諾する場合だけ、もう一度書き込んでください。"),
        <.form(^.method := "post", ^.action := "/test/bbs.cgi")
      )
    )

  private def exposed(mode: ShikibetsuMode): String = mode match {
    case ShikibetsuMode.Ken  => "国と地域（都道府県など）"
    case ShikibetsuMode.City => "国、地域（都道府県など）と市区町村"
    case ShikibetsuMode.As   => "接続元のAS番号（回線事業者）"
    case _                   => "国、地域（都道府県など）と接続元のAS番号（回線事業者）"
  }
}
