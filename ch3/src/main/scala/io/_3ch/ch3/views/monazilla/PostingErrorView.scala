package io._3ch.ch3.views.monazilla

import io._3ch.ch3.common.model.posting.{CapHandle, PostForm}
import japgolly.scalajs.react.vdom.html_<^.*

/** 書き込みエラー画面。専ブラはプロトコルコメントとエラー文を読み取るので、その位置と文言を変えない */
object PostingErrorView {
  import LegacyHtml.*

  private val AccessRestrictionWiki =
    "https://wiki.3chbbs.com/index.php/%E3%82%A2%E3%82%AF%E3%82%BB%E3%82%B9%E8%A6%8F%E5%88%B6%E4%B8%AD%E3%81%A7%E3%82%82%E6%9B%B8%E3%81%91%E3%82%8B%E6%9D%BF"
  private val TroubleshootingWiki =
    "https://wiki.3chbbs.com/index.php/%E6%9B%B8%E3%81%8D%E8%BE%BC%E3%82%81%E3%81%AA%E3%81%84%E6%99%82%E3%81%AE%E6%97%A9%E8%A6%8B%E8%A1%A8"

  /**
   * message はエラー文の HTML 断片（改行は br）、form はサニタイズ済みの投稿フォームで、どちらもエスケープ済みなのでそのまま差し込む。
   * メール欄のキャップのパスワードは出さない。host は未加工の接続元表示なので、描画時にエスケープする。charset は応答の文字コード名（Shift_JIS か UTF-8）
   */
  def apply(form: PostForm, host: String, message: String, charset: String): VdomElement = {
    <.html(
      <.head(
        <.titleTag("ＥＲＲＯＲ！"),
        <.meta(^.httpEquiv := "Content-Type", ^.contentAttr := ("text/html; charset=" + charset))
      ),
      <.body(
        ^.bgcolor := "#FFFFFF",
        raw(<.span, "<!-- 2ch_X:error -->"),
        <.font(
          ^.sizeAttr := "+1",
          ^.colorAttr := "#FF0000",
          raw(<.b, "ERROR: " + message)
        ),
        <.ul(
          <.br,
          "ホスト",
          <.b(host),
          <.br,
          raw(<.b, form.subject + " "),
          <.br,
          "\n名前： ",
          raw(<.b, form.name),
          <.br,
          raw(<.span, "E-mail： " + CapHandle.withoutPassword(form.mail)),
          <.br,
          "\n内容：",
          <.br,
          raw(<.span, form.message),
          <.br,
          <.br
        ),
        <.a(^.href := AccessRestrictionWiki, "★ アクセス規制中でも書ける板 ★"),
        <.br,
        <.br,
        <.hr,
        "\nこちらでリロードしてください。",
        <.a(^.href := ("/test/read.cgi/" + form.bbs + "/" + form.key + "/"), " GO! "),
        <.br,
        "\n自分で解決してみよう! ",
        <.a(^.href := TroubleshootingWiki, "書き込めない時の早見表"),
        <.br,
        "\n分からないことがあったら",
        <.a(^.href := "https://www.3ch.io/html/guide/", "３ちゃんねるガイド"),
        "へ。。。",
        <.br,
        <.br,
        <.p
      )
    )
  }
}
