package io._3ch.bbsclient.islands.thread

import scala.scalajs.js

class ThreadRowsSuite extends munit.FunSuite {
  test("不正な行を除いてもレス番号は詰めず、同じ返信先は1回だけ数える") {
    val dat = """name<>sage<>2025/01/01(水) 09:00:00.12 ID:abc<> hello <>title
                |invalid
                |name<><>2025/01/01(水) 09:01:00 ID:abc<> &gt;&gt;1 <br> <b>&gt;&gt;1</b> &amp; &lt;x&gt; <>
                |""".stripMargin
    val thread = ThreadRows.parse(dat)
    assertEquals(thread.byNumber.keySet, Set(1, 3))
    assertEquals(thread.byId("ID:abc").map(_.number), Vector(1, 3))
    assertEquals(thread.replies(1).map(_.number), Vector(3))
    assertEquals(thread.byNumber(3).quote, "> >>1\n> >>1 & <x>\n")
  }

  test("日付欄は日本時間として読み、時刻がないときは経過時間を出さない") {
    val now = js.Date.UTC(2025, 0, 1, 0, 18, 0, 0)
    assertEquals(ThreadRows.elapsed("2025/01/01(水) 09:00:00", now), Some("18分前"))
    assertEquals(ThreadRows.elapsed("あぼーん", now), None)
  }

  test("ツリーには、最初の返信先が前にあるレスだけを入れ、>>1 への返信は入れない") {
    val messages = Vector("a", "&gt;&gt;1", "&gt;&gt;2 &gt;&gt;1", "&gt;&gt;9", "&gt;&gt;5", "&gt;&gt;3")
    val thread = ThreadRows.parse(messages.map(message => s"n<><>d<>$message<>\n").mkString)
    assertEquals(thread.children.view.mapValues(_.map(_.number)).toMap, Map(2 -> Vector(3), 3 -> Vector(6)))
  }

  test("途中からの行は、渡した番号から数える") {
    assertEquals(ThreadRows.parse("n<><>d<>a<>\nn<><>d<>b<>\n", 51).rows.map(_.number), Vector(51, 52))
  }

  test("コピーする文字列は、タグと文字参照を戻す") {
    val row = ThreadRows.parse("名無し </b>(ﾜｯﾁｮｲ)<b><>sage<>2025/01/01(水) 09:00:00 ID:abc<> 1 <br> &lt;2&gt; <>t\n").rows(0)
    assertEquals(row.text, "1 ：名無し (ﾜｯﾁｮｲ)[sage]：2025/01/01(水) 09:00:00 ID:abc\n1\n<2>")
  }

  test("ミュートしたIDとNGワードを含むレスを隠す") {
    val rows = ThreadRows.parse("a<><>x ID:abc<>hello<>\nspam<><>x ID:def<>hello<>\na<><>x ID:ghi<>hello<>\n").rows
    val filter = PostFilter(Vector("ID:abc"), PostFilter.lines(" spam \n\nspam"))
    assertEquals(filter.words, Vector("spam"))
    assertEquals(rows.filterNot(filter.hides).map(_.number), Vector(3))
  }
}
