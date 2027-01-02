package io._3ch.ch3.views.monazilla

import io._3ch.ch3.common.model.posting.{CapHandle, PostForm}

/**
  * 専ブラの書き込み確認画面
  *
  * PHP 版（V3）の HTML をそのまま使う
  * 専ブラは応答の Cookie を付けて、同じ内容を再送する
  */
object PostingConfirmationView {

  /** 暗号化されていない接続であることの警告 */
  private val PlainHttpWarning = List(
    """<br><br><b><font color="#FF0000">この接続はHTTP接続で行われており、TLS暗号化されていません。""",
    "HTTPSで始まるURLで登録したにも関わらずこのメッセージが表示されている場合、お使いの2ch専用ブラウザが暗号化通信に対応していない可能性があります。",
    "この状態でも書き込みはできますが、書き込み内容やセッションが漏洩するおそれがあります。",
    "暗号化通信に対応した専用ブラウザに切り替えるか、Web版でのご利用をおすすめします。</font></b>"
  ).mkString("<br>")

  /**
    * 書き込み確認画面を生成します
    *
    * HTTPで接続していれば、暗号化されていないことを赤文字で知らせる
    * フォームの値はサニタイズ済みなので、そのまま差し込む
    * メール欄のキャップのパスワードは出さない
    *
    * @param form サニタイズ済みで、専ブラトークンを除いた投稿フォーム
    * @param charset 応答の文字コード名
    * @param plainHttp HTTPで接続しているか
    * @return 画面の HTML
    */
  def apply(form: PostForm, charset: String, plainHttp: Boolean): String =
    List(
      "<html><!-- 2ch_X:cookie --><head><title>■ 書き込み確認 ■</title>",
      s"""<meta http-equiv="Content-Type" content="text/html; charset=$charset">""",
      """<meta name="viewport" content="width=device-width,initial-scale=1.0,minimum-scale=1.0,maximum-scale=1.6,user-scalable=yes" />""",
      "</head><body bgcolor=#EEEEEE text=#000000><font size=+1 color=#FF0000><b>書きこみ＆クッキー確認</b></font>",
      if (plainHttp) PlainHttpWarning else "",
      "<ul><br><br>",
      s"<b>${form.subject} </b><br>名前： ${form.name}<br>E-mail： ${CapHandle.withoutPassword(form.mail)}<br>",
      s"内容：<br>${form.message}<br><br></ul><b>投稿確認<br>",
      """<b style="color: #F00; font-size: larger;">この書き込みで本当にいいですか？<br>""",
      "犯罪予告や犯罪示唆、誹謗中傷、性的な出会いを目的とした書き込みでないか今一度確認してくださいね。</b><br>",
      "・投稿者は、投稿に関して発生する責任が全て投稿者に帰すことを承諾します。<br>",
      "・投稿者は、話題と無関係な広告の投稿に関して、相応の費用を支払うことを承諾します。<br>",
      "・投稿者は、掲示板運営者が指定する第三者に対して、一切の権利（第三者に対して再許諾する権利を含みます）を許諾しないことを承諾します。<br>",
      "・投稿者は、掲示板運営者あるいはその指定する者に対して、著作者人格権を一切行使しないことを承諾します。<br></b>",
      "変更する場合は戻るボタンで戻って書き直してください。<br><br>",
      "現在、荒らし対策でクッキーを設定していないと書きこみできないようにしています。<br>",
      "<font size=-1>(登録されている情報が変わるとこの画面がでます。)</font><br>",
      """<b style="color: #F00; font-size: larger;">この画面が繰り返し出る場合はcookieを削除してみてください。</b><br></body><br></html>"""
    ).mkString
}
