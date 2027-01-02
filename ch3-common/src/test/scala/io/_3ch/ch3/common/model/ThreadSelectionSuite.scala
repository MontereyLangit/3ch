package io._3ch.ch3.common.model

import munit.FunSuite

class ThreadSelectionSuite extends FunSuite {
  test("範囲の指定を読み取り、末尾までの表示かどうかを区別する") {
    def read(text: String): Option[(Boolean, (Int, Int))] = ThreadSelection.parse(text).map(s => (s.follows, s.bounds(120)))
    assertEquals(read(""), Some((true, (0, 120))))
    assertEquals(read("l50"), Some((true, (70, 120))))
    assertEquals(read("l500"), Some((true, (0, 120))))
    assertEquals(read("12"), Some((false, (11, 12))))
    assertEquals(read("1-100"), Some((false, (0, 100))))
    assertEquals(read("101-"), Some((true, (100, 120))))
    Seq("0", "l0", "5-3", "-5", "abc").foreach(text => assertEquals(read(text), None, text))
  }
}
