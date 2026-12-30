package io._3ch.bbs.model.posting

import io._3ch.bbs.model.entity.AccountExp
import io._3ch.common.model.BbsSettings

final class PhoebeLevelSuite extends munit.FunSuite {
  test("板とスレの高い方を要求し、不正値で緩めない") {
    def settings(n: String) = BbsSettings.parse("BBS_PHOEBE=" + n, "<>")
    assertEquals(PhoebeLevel.required(settings("4"), settings("1")), 4)
    assertEquals(PhoebeLevel.required(settings("0"), settings("3")), 3)
    assertEquals(PhoebeLevel.required(settings("bad"), settings("0")), 11)
  }

  test("時間と成功回数の両境界、メールの有無と未認証") {
    for ((lv, email, hours) <- List((0, false, 23), (1, false, 529), (3, true, 23), (5, true, 69), (5, false, 92))) {
      val end = 1000L + hours * 3600000L
      def next(count: Int, time: Long) = PhoebeLevel.promotion(lv, lv >= 3, email, AccountExp(count, 1000L, time), time)
      assertEquals(next(hours - 1, end), None)
      assertEquals(next(hours, end - 1), None)
      assertEquals(next(hours, end), Some(lv + 1))
      assertEquals(next(hours + 1, end + 1), Some(lv + 1))
    }
    for (lv <- List(2, 9, 10))
      assertEquals(PhoebeLevel.promotion(lv, lv >= 3, true, AccountExp(10000, 0, 0), 99999999999L), None)
  }
}
