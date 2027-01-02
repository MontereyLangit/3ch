package io._3ch.ch3.views

import io._3ch.ch3.views.components.subback.BoardMarkup
import io._3ch.ch3.common.model.{BbsSubjects, BoardId, FeedTab}

class BoardIndexSuite extends munit.FunSuite {
  private val props = BoardIndexProps(
    title = "テスト板",
    headText = "<b>ローカルルール</b>",
    bbs = BoardId.create("sample").toOption.get,
    subjects = BbsSubjects.create("1800000001.dat<>実スレ &amp; &lt;script&gt; (3)\n1800000002.dat<>次の話題 (7)\n9240000001.dat<>共通のお知らせ (12)\n"),
    query = "",
    sort = "new",
    tab = FeedTab.Latest,
    time = "1800000100",
    imgurClientId = "",
    now = 1800000100000d,
    postCount = 3,
    menu = Vector.empty,
    titlePicture = None
  )

  /** island の data-serialized-props は見える描画ではないので除く */
  private def render(props: BoardIndexProps): String =
    BoardMarkup(BoardIndexView.Component(props).rawElement).replaceAll("data-serialized-props=\"[^\"]*\"", "")

  test("フィードは、スレごとの範囲リンクと返信フォームを1つのislandの中に描画する") {
    val feed = render(props)
    assert("component-name=\"/app/islands/feed.tsx\"[^>]*><nav[^>]*class=\"feed-header ".r.findFirstIn(feed).isDefined, feed)
    assert(feed.contains("class=\"thread relative feed-content "))
    assert(feed.contains("data-draft-key=\"sample/1800000001\""))
    assert(feed.contains("href=\"/test/read.cgi/sample/1800000001/l50\""))
    assert(feed.contains("実スレ &amp; &lt;script&gt;"))
    assert(feed.contains("<b>ローカルルール</b>"))
    assert(feed.contains("href=\"/sample/subback/\""))
    assert(feed.contains("href=\"/test/read.cgi/924/9240000001/\""))
    assert(!feed.contains("class=\"subback"))
  }

  test("看板画像は指定した板にだけ出す") {
    val picture = "<div class=\"bbs-img [^>]*><img src=\"/static/a\\.png\"[^>]*referrerPolicy=\"no-referrer\"".r
    assert(picture.findFirstIn(render(props.copy(titlePicture = Some("/static/a.png")))).isDefined)
    assert(!render(props).contains("bbs-img"))
  }

  test("タブと検索フォームは検索語・並び順・選択中のタブを引き継ぐ") {
    val html = render(props.copy(tab = FeedTab.Trend, query = "A&B", sort = "res"))
    for ((tab, title) <- List("latest" -> "最新スレッド", "recommended" -> "おすすめ", "trend" -> "トレンド")) {
      assert(html.contains(s"/sample/?tab=$tab&amp;q=A%26B&amp;sort=res"))
      assert(html.contains(title))
    }
    assert(html.contains("href=\"/sample/subback/?q=A%26B&amp;sort=res\""))
    assert("<a[^>]*aria-current=\"page\"[^>]*>トレンド</a>".r.findFirstIn(html).isDefined, html)
    assert(html.contains("""name="tab" value="trend""""))
    assert(html.contains("placeholder=\"スレッドタイトル\""))
    assert(html.contains("""rows="3""""))
    assert(!html.contains("""class="side-panel"""))
  }
}
