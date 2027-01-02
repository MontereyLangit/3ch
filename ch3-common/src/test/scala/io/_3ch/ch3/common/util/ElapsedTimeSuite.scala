package io._3ch.ch3.common.util

class ElapsedTimeSuite extends munit.FunSuite {
  test("経過時間は分・時間・日の境目で単位を変え、未来の時刻は0分にする") {
    val minute = 60000d
    val expected = List(-5d -> "0分", 0d -> "0分", 59d -> "59分", 60d -> "1時間", 1439d -> "23時間", 1440d -> "1日", 4320d -> "3日")
    expected.foreach { (minutes, text) => assertEquals(ElapsedTime.format(1e12, 1e12 + minutes * minute), text) }
  }
}
