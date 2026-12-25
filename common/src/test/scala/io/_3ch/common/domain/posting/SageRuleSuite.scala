package io._3ch.common.domain.posting

import io._3ch.common.domain.BbsSettings

class SageRuleSuite extends munit.FunSuite {
  private val key = "1699990000"
  private val now = "1700000000"
  private val input = SageInput(mailSage = false, unixtime = now, roll = 0.5, boardForceSage = None, boardLive = None)
  private def sage(input: SageInput, thread: String = "", number: Int = 2): Boolean =
    input.sage(number, key, BbsSettings.parse(thread, "<>"))

  test("スレ立ては常に上げる") {
    assert(!sage(input.copy(mailSage = true, boardLive = Some("checked"), boardForceSage = Some("1")), number = 1))
  }

  test("メール欄の sage は設定に関わらず sage") {
    assert(sage(input.copy(mailSage = true)))
    assert(!sage(input))
  }

  test("BBS_FORCE_SAGE は key からの秒数をちょうど過ぎるまで上げ、過ぎたら sage") {
    val cases = Seq("1699993599" -> false, "1699993600" -> false, "1699993601" -> true)
    cases.foreach { case (unixtime, expected) =>
      assertEquals(sage(input.copy(unixtime = unixtime, boardForceSage = Some("3600"))), expected, s"板 $unixtime")
      assertEquals(sage(input.copy(unixtime = unixtime), "BBS_FORCE_SAGE=3600<>"), expected, s"スレ $unixtime")
    }
  }

  test("BBS_FORCE_SAGE は板とスレの短いほうが効き、数でない値と空は効かない") {
    val at = input.copy(unixtime = "1699991000")
    assert(sage(at.copy(boardForceSage = Some("600")), "BBS_FORCE_SAGE=3600<>"), "板を短くすると書き写した値の長いスレにも効く")
    assert(sage(at.copy(boardForceSage = Some("3600")), "BBS_FORCE_SAGE=600<>"), "板を長くしてもスレの短い値が効く")
    assert(sage(at.copy(boardForceSage = Some("abc")), "BBS_FORCE_SAGE=600<>"))
    assert(sage(at.copy(boardForceSage = Some("600")), "BBS_FORCE_SAGE=abc<>"))
    assert(!sage(at.copy(boardForceSage = Some("abc")), "BBS_FORCE_SAGE=xyz<>"))
    assert(!sage(at.copy(boardForceSage = Some("")), "BBS_FORCE_SAGE=<>"))
  }

  test("BBS_LIVE は乱数が 0.1 以上なら sage で、スレの値を板より優先する") {
    val live = input.copy(boardLive = Some("checked"))
    assert(sage(live.copy(roll = 0.1)))
    assert(!sage(live.copy(roll = 0.05)))
    assert(!sage(live, "BBS_LIVE=<>"))
    assert(sage(input, "BBS_LIVE=checked<>"))
    assert(!sage(input.copy(boardLive = Some("on"))))
  }
}
