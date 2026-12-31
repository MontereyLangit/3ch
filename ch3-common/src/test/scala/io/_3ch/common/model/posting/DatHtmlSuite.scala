package io._3ch.common.model.posting

import munit.FunSuite

class DatHtmlSuite extends FunSuite {
  private val url = "/test/read.cgi/b/1/"
  private def check(value: String, expected: String): Unit = assertEquals(DatHtml.render(value, url), expected, value)
  private def link(number: Int): String = s"""<a href="$url#$number" class="text-blue-700 underline">&gt;&gt;$number</a>"""

  test("過去ログの装飾、リンク、画像のタグを残す") {
    check("a <br> b<BR/>c", "a<br>b<br>c")
    check("<font color=red size='+1' face=x>赤</font> <b>太</b>", "<font color=\"red\" size=\"+1\">赤</font> <b>太</b>")
    check("本文<hr><font color=\"red\">※</font>", "本文<hr><font color=\"red\">※</font>")
    check(
      "<a href=\"http://example.com/?a=1&b=2\" target=\"_blank\">x</a>",
      "<a href=\"http://example.com/?a=1&amp;b=2\" rel=\"nofollow noopener noreferrer\">x</a>"
    )
    check("<img src=\"https://example.com/a.png\" onerror=\"x()\">", "<img src=\"https://example.com/a.png\" alt=\"\" loading=\"lazy\">")
  }

  test(">>n をリンクにし、過去ログの相対リンクも同じリンクに直す") {
    check("&gt;&gt;12 と >>3", s"${link(12)} と ${link(3)}")
    check("<a href=\"../test/read.cgi/b/1/5\" target=\"_blank\">&gt;&gt;5</a>", link(5))
    check("<a href=\"/x\">&gt;&gt;5</a>", "<a href=\"/x\" rel=\"nofollow noopener noreferrer\">&gt;&gt;5</a>")
  }

  test("スクリプトを実行できる書き方は文字にするか除く") {
    check("<script>alert(1)</script>", "&lt;script&gt;alert(1)&lt;/script&gt;")
    check("<b onclick=\"x()\">a</b>", "<b>a</b>")
    check("<a href=\"javascript:x()\">a</a>", "a")
    check("<a href=\"//evil.example/\">a</a>", "a")
    check("<font color='red\" onclick=x'>a</font>", "<font>a</font>")
    check("<svg/onload=x()>", "&lt;svg/onload=x()&gt;")
    check("<img src=x onerror=x()>", "&lt;img src=x onerror=x()&gt;")
    check("<b <script>x</script>", "&lt;b &lt;script&gt;x&lt;/script&gt;")
    check("<!-- a -->", "&lt;!-- a --&gt;")
  }

  test("エスケープ済みの文字はそのまま、閉じ忘れや余分な終了タグは補正する") {
    check("&lt;b&gt; &amp;lt; &#9733; a&b \"", "&lt;b&gt; &amp;lt; &#9733; a&amp;b &quot;")
    check("<b><i>a", "<b><i>a</i></b>")
    check("<b><i>a</b>b</i>", "<b><i>a</i></b>b")
    check("a</div></font>", "a&lt;/div&gt;")
    check("<b>名前 </b>(ID)<b></b>", "<b>名前 </b>(ID)<b></b>")
  }
}
