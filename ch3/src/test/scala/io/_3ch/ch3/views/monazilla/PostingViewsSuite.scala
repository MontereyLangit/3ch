package io._3ch.ch3.views.monazilla

import io._3ch.ch3.MonazillaRenderer
import io._3ch.ch3.common.model.posting.PostForm
import japgolly.scalajs.react.vdom.html_<^.VdomElement

class PostingViewsSuite extends munit.FunSuite {

  private def render(view: VdomElement): String = MonazillaRenderer.markup(view.rawElement)

  private val Form = PostForm(
    name = "名前 &amp;",
    mail = "a&amp;b",
    message = "本文 &lt;script&gt;<br>次行",
    subject = "題名 &lt;test&gt;",
    bbs = "sample",
    key = "1700000000"
  )

  test("完了画面は文字コード宣言・5秒後の移動先・固定文言を出し、クライアントスクリプトを含まない") {
    val html = render(PostingSuccessView(Form, "Shift_JIS"))
    assertEquals(
      html,
      "<html lang=\"ja\"><head><title>書きこみました。</title>" +
        "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\"/>" +
        "<meta content=\"5;URL=/test/read.cgi/sample/1700000000/\" http-equiv=\"refresh\"/></head>" +
        "<body><span><!-- 2ch_X:true --></span>書きこみが終わりました。<br/><br/>\n画面を切り替えるまでしばらくお待ち下さい。<br/><br/><br/><br/><br/><br/><br/><center></center></body></html>"
    )
  }

  test("完了画面はUTF-8の応答では文字コード宣言もUTF-8にする") {
    assert(render(PostingSuccessView(Form, "UTF-8")).contains("content=\"text/html; charset=UTF-8\""))
  }

  test("エラー画面はプロトコルコメントを先頭のspanに置き、エスケープ済みのフォーム断片を二重にエスケープしない") {
    val html = render(PostingErrorView(Form, "192.0.2.1", "本文がありません！", "Shift_JIS"))
    assert(html.contains(
      "<body bgcolor=\"#FFFFFF\"><span><!-- 2ch_X:error --></span><font size=\"+1\" color=\"#FF0000\"><b>ERROR: 本文がありません！</b></font>"
    ))
    assert(html.contains(
      "ホスト<b>192.0.2.1</b><br/><b>題名 &lt;test&gt; </b><br/>\n名前： <b>名前 &amp;</b><br/><span>E-mail： a&amp;b</span><br/>\n内容：<br/><span>本文 &lt;script&gt;<br>次行</span>"
    ))
    assert(!html.contains("&amp;lt;"))
    assert(!html.contains("&amp;amp;"))
    assert(html.contains("<a href=\"/test/read.cgi/sample/1700000000/\"> GO! </a>"))
    assert(html.contains("content=\"text/html; charset=Shift_JIS\""))
  }

  test("エラー文はHTML断片としてそのまま出す（改行のbrとリンクを保つ）") {
    val html = render(PostingErrorView(Form, "192.0.2.1", "書き込めません。<br><a href=\"/sample/\">板へ戻る</a>", "UTF-8"))
    assert(html.contains("<b>ERROR: 書き込めません。<br><a href=\"/sample/\">板へ戻る</a></b>"))
  }

  test("確認画面はタイトルとプロトコルコメントを持ち、エスケープ済みの入力値を二重にエスケープせずに出す") {
    val html = PostingConfirmationView(Form, "Shift_JIS", false)
    assert(!html.contains("この接続はHTTP接続"))
    assert(html.startsWith("<html><!-- 2ch_X:cookie --><head><title>■ 書き込み確認 ■</title>"))
    assert(html.contains("content=\"text/html; charset=Shift_JIS\""))
    assert(html.contains(
      "<b>題名 &lt;test&gt; </b><br>名前： 名前 &amp;<br>E-mail： a&amp;b<br>内容：<br>本文 &lt;script&gt;<br>次行<br><br></ul>"
    ))
    assert(!html.contains("<input"))
  }

  test("KB-53: HTTPで接続した確認画面では、暗号化されていないことを赤文字で知らせる") {
    assert(PostingConfirmationView(Form, "Shift_JIS", true).contains(
      "<b><font color=\"#FF0000\">この接続はHTTP接続で行われており、TLS暗号化されていません。<br>" +
        "HTTPSで始まるURLで登録したにも関わらずこのメッセージが表示されている場合、お使いの2ch専用ブラウザが暗号化通信に対応していない可能性があります。<br>" +
        "この状態でも書き込みはできますが、書き込み内容やセッションが漏洩するおそれがあります。<br>" +
        "暗号化通信に対応した専用ブラウザに切り替えるか、Web版でのご利用をおすすめします。</font></b>"
    ))
  }

  test("確認画面はメール欄のキャップのパスワードを出さない") {
    val html = PostingConfirmationView(Form.copy(mail = "sage#secret"), "Shift_JIS", false)
    assert(html.contains("E-mail： sage<br>"))
    assert(!html.contains("secret"))
  }

  test("ホストは未加工の接続元表示なので、転送ヘッダ由来の山括弧もエスケープする") {
    val html = render(PostingErrorView(Form, "192.0.2.1<198.51.100.1,<script>>", "x", "Shift_JIS"))
    assert(html.contains("ホスト<b>192.0.2.1&lt;198.51.100.1,&lt;script&gt;&gt;</b>"))
    assert(!html.contains("<script>"))
  }
}
