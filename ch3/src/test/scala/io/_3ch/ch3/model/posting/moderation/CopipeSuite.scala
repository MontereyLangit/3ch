package io._3ch.ch3.model.posting.moderation

import munit.FunSuite

class CopipeSuite extends FunSuite {
  test("畳み込みレベルは無ければ3で、空と範囲外では判定しない") {
    assertEquals(Seq(None, Some("0"), Some(" 5 "), Some("3/86400")).map(Copipe.level), Seq(Some(3), Some(0), Some(5), Some(3)))
    assertEquals(Seq("", "6", "-1", "on").map(value => Copipe.level(Some(value))), Seq(None, None, None, None))
  }

  /** 左の2つの本文を同じとみなす最小のレベル */
  private val cases = Seq(
    ("aaa", "a", 1),
    ("見て https://example.com/a", "見て　<br>http://example.net/b?c=1", 2),
    ("&gt;&gt;12 すごーーい", "&gt;&gt;345 すごーい", 3),
    ("テスト！ Ａ1&#9829;", "テスト a 2", 4),
    ("カタカナ<br>カタカナ<br>12", "かたかな", 5)
  )

  test("畳み込みレベルが上がるほど、細かい違いを無視する") {
    cases.foreach { (a, b, minimum) =>
      (0 to 5).foreach(level => {
        val folded = (Copipe.fold(level, a), Copipe.fold(level, b))
        assertEquals(folded._1 == folded._2, level >= minimum, s"$level: $folded")
      })
    }
  }

  test("漢字の繰り返しはレベル3でも残し、畳み込むと空になる本文は元の本文で比べる") {
    assertNotEquals(Copipe.key(3, "草草草"), Copipe.key(3, "草"))
    assertNotEquals(Copipe.key(5, "！！"), Copipe.key(5, "？？"))
  }

  test("待ち時間は、直近3600秒の書き込みなら3600秒、それより古ければ1日から引く") {
    val now = 1700000000000L
    assertEquals(Seq(0L, 600L, 3599L, 3600L, 86399L).map(ago => Copipe.waitSeconds(now - ago * 1000, now)), Seq(3600, 3000, 1, 82800, 1))
  }
}
