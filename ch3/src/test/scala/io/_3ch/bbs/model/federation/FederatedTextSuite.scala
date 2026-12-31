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
    assert(html.endsWith("<br>ID:abc</p>"), html)
    assert(!html.contains("<b>"), html)
  }

  test("返信先を指すアンカーは、本文の先頭に単独であるときだけ除く") {
    def rest(message: String): String = FederatedText.fromHtml(FederatedText.withoutAnchor(message, 2))
    assertEquals(rest(" &gt;&gt;2 <br> どうも "), "どうも")
    assertEquals(rest(" &gt;&gt;2 どうも "), "どうも")
    val kept = List(
      "&gt;&gt;2の言う通り" -> ">>2の言う通り",
      "&gt;&gt;2 &gt;&gt;3 <br> どうも" -> ">>2 >>3\nどうも",
      "&gt;&gt;2 <br> はい <br> &gt;&gt;3 <br> いいえ" -> ">>2\nはい\n>>3\nいいえ",
      "昨日 &gt;&gt;2 が" -> "昨日 >>2 が",
      "&gt;&gt;2-5 <br> どうも" -> ">>2-5\nどうも",
      "&gt;&gt;2,3 <br> どうも" -> ">>2,3\nどうも",
      "&gt;&gt;20 <br> どうも" -> ">>20\nどうも",
      "&gt;&gt;2" -> ">>2"
    )
    kept.foreach { (message, expected) => assertEquals(rest(s" $message "), expected) }
  }

  test("MFMに残るアンカーは引用にならないようにリンクにする") {
    assertEquals(
      FederatedText.toMfm(" &gt;&gt;3 <br> &gt; b ", "https://3ch.example/t/", "ID:abc"),
      "[>>3](https://3ch.example/t/#3)\n> b\nID:abc"
    )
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

  test("投稿者の表示は、ID、識別子、スレ主の印のうち有るものを並べ、読み戻せる") {
    val name = "名無しさん </b>(ﾜｯﾁｮｲW)<b>"
    assertEquals(FederatedText.signature("ID:abc", s"$name </b>(主)<b>"), "[ID:abc (ﾜｯﾁｮｲW) (主)]")
    assertEquals(FederatedText.signature("ID:abc", "名無しさん </b>(主)<b>"), "[ID:abc (主)]")
    assertEquals(FederatedText.signature("", name), "[(ﾜｯﾁｮｲW)]")
    assertEquals(FederatedText.signature("", "名無しさん"), "")
    for {
      id <- List(Some("abc"), None)
      slip <- List(Some("ﾜｯﾁｮｲW"), None)
      owner <- List(true, false) if id.isDefined || slip.isDefined
    } {
      val shown = "名前" + slip.fold("")(value => s" </b>($value)<b>") + (if (owner) " </b>(主)<b>" else "")
      val text = "本文\n" + FederatedText.signature(id.fold("")(value => s"ID:$value"), shown)
      assertEquals(FederatedText.splitSignature(text), ("本文", Some(PosterSignature(id, slip, owner))))
    }
  }
}
