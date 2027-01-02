package io._3ch.ch3.common.model.identity

import io._3ch.ch3.common.model.BbsSettings
import munit.FunSuite

import scala.collection.immutable.ListMap

class AsnNicknameSuite extends FunSuite {
  private def settings(value: String): BbsSettings = BbsSettings(ListMap("BBS_ASN_NICKNAMES" -> value))

  test("スレ設定を優先し、空欄と重複を除く") {
    assertEquals(AsnNickname.resolve(settings("板"), Some(settings("赤座, 船見,,赤座"))), Vector("赤座", "船見"))
  }

  test("不正な表示名を含む設定は使わない") {
    List("", ",", "名前,<br>", "A" * 17, "a&b", "x\ny").foreach { value =>
      assertEquals(AsnNickname.resolve(settings("板"), Some(settings(value))), Vector("板"))
    }
    assertEquals(AsnNickname.resolve(settings(""), None).head, "ﾜｯﾁｮｲ")
  }

  test("期間と実板の境界を区別する") {
    val key = AsnNickname.input("a", IdPeriod(7, 0), 1L)
    assertNotEquals(key, AsnNickname.input("a", IdPeriod(7, 1), 1L))
    assertNotEquals(key, AsnNickname.input("a", IdPeriod(1, 0), 1L))
    assertNotEquals(key, AsnNickname.input("b", IdPeriod(7, 0), 1L))
    assertEquals(AsnNickname.select(Vector("a", "b", "c"), -1), "a")
  }
}
