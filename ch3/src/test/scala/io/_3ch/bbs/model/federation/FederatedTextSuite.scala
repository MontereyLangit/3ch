package io._3ch.bbs.model.federation

class FederatedTextSuite extends munit.FunSuite {

  test("HTMLを改行を含む文字列にし、文字参照は1度だけ戻す") {
    assertEquals(FederatedText.fromHtml("<p>a<br>b</p><p>c &amp;lt; &#x3042;</p>"), "a\nb\n\nc &lt; あ")
    assertEquals(FederatedText.fromHtml("<ul><li>1</li><li>2</li></ul>"), "1\n2")
  }

  test("scriptの中身とコメントとタグは残さない") {
    assertEquals(FederatedText.fromHtml("<script>alert(1)</script>x<!-- y --><img src=a onerror=\"z>\">w"), "xw")
  }

  test("リンクは表示がURLと違うときだけURLを足し、メンションには足さない") {
    assertEquals(FederatedText.fromHtml("<a href=\"https://a.example/x\">ここ</a>"), "ここ https://a.example/x")
    assertEquals(FederatedText.fromHtml("<a href=\"https://a.example/x\">https://a.example/x</a>"), "https://a.example/x")
    assertEquals(FederatedText.fromHtml("<a href=\"https://a.example/@u\">@<span>u</span></a> hi"), "@u hi")
    assertEquals(FederatedText.fromHtml("<a href=\"javascript:alert(1)\">x</a>"), "x")
  }

  test("配送するHTMLではURLとアンカーをリンクにし、IDを末尾に付ける") {
    val html = FederatedText.toHtml("&lt;b&gt; <br> https://a.example/?a=1&amp;b=2 <br> &gt;&gt;2", "https://3ch.example/t/", "ID:abc")
    assert(html.contains("&lt;b&gt;"), html)
    assert(
      html.contains("<a href=\"https://a.example/?a=1&amp;b=2\" rel=\"nofollow noopener noreferrer\">https://a.example/?a=1&amp;b=2</a>"),
      html
    )
    assert(html.endsWith("<p>ID:abc</p>"), html)
    assert(!html.contains("<b>"), html)
  }

  test("最初のアンカーを読む") {
    assertEquals(FederatedText.firstAnchor("&gt;&gt;12 <br> &gt;&gt;3"), Some(12))
    assertEquals(FederatedText.firstAnchor("&gt;&gt;1000"), None)
    assertEquals(FederatedText.firstAnchor("なし"), None)
  }

  test("先頭のメンションだけを除く") {
    assertEquals(FederatedText.withoutMentions("@a@b.example @c hello @d"), "hello @d")
    assertEquals(FederatedText.withoutMention("x @bbs_news@3ch.example y @bbs_news2", "bbs_news"), "x y @bbs_news2")
  }
}
