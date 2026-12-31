package io._3ch.bbsclient.islands.feed

import scala.scalajs.js

class FeedRowsSuite extends munit.FunSuite {
  test("不正な行を除いてもレス番号は詰めず、同じ返信先は1回だけ数える") {
    val dat = """name<>sage<>2025/01/01(水) 09:00:00.12 ID:abc<> hello <>title
                |invalid
                |name<><>2025/01/01(水) 09:01:00 ID:abc<> &gt;&gt;1 <br> <b>&gt;&gt;1</b> &amp; &lt;x&gt; <>
                |""".stripMargin
    val feed = FeedRows.parse(dat)
    assertEquals(feed.byNumber.keySet, Set(1, 3))
    assertEquals(feed.byId("ID:abc").map(_.number), Vector(1, 3))
    assertEquals(feed.replies(1).map(_.number), Vector(3))
    assertEquals(feed.byNumber(3).quote, "> >>1\n> >>1 & <x>\n")
  }

  test("日付欄は日本時間として読み、時刻がないときは経過時間を出さない") {
    val now = js.Date.UTC(2025, 0, 1, 0, 18, 0, 0)
    assertEquals(FeedRows.elapsed("2025/01/01(水) 09:00:00", now), Some("18分前"))
    assertEquals(FeedRows.elapsed("あぼーん", now), None)
  }
}
