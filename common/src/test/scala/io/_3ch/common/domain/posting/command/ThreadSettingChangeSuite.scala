package io._3ch.common.domain.posting.command

import io._3ch.common.domain.posting.command.ThreadSettingKey.{ForceSage, Live, Phoebe}
import io._3ch.common.domain.posting.command.ThreadSettingValue.{Flag, Level, Seconds}
import munit.FunSuite

class ThreadSettingChangeSuite extends FunSuite {
  test("Raise は板とスレの高いほうより上げるときだけ書く") {
    val raise = ThreadSettingChange(Phoebe, Level(3), ChangeRule.Raise, None)
    assertEquals(raise.next(None), Some(Level(3)))
    assertEquals(raise.next(Some("2")), Some(Level(3)))
    assertEquals(raise.next(Some("3")), None)
    assertEquals(raise.next(Some("5")), None)
    assertEquals(raise.next(Some("abc")), Some(Level(3)), "不正な値は 0 として扱う")
    assertEquals(raise.copy(board = Some("5")).next(None), None)
    assertEquals(raise.copy(board = Some("5")).next(Some("2")), None, "効く値は板の 5 なので書かない")
  }

  test("BBS_LIVE の Raise は入れるだけで、外す指定は何もしない") {
    val on = ThreadSettingChange(Live, Flag(true), ChangeRule.Raise, Some(""))
    assertEquals(on.next(Some("")), Some(Flag(true)))
    assertEquals(on.next(Some("checked")), None)
    assertEquals(on.copy(value = Flag(false)).next(Some("checked")), None)
    assertEquals(on.copy(value = Flag(false), board = Some("checked")).next(None), None)
  }

  test("Lower は板とスレの短いほうより短くするときだけ書く") {
    def lower(seconds: Long) = ThreadSettingChange(ForceSage, Seconds(seconds), ChangeRule.Lower, Some("600"))
    assertEquals(lower(1800).next(Some("3600")), None, "板の 600 より延ばせない")
    assertEquals(lower(600).next(Some("3600")), None)
    assertEquals(lower(300).next(Some("3600")), Some(Seconds(300)))
    assertEquals(lower(300).next(Some("200")), None)
    assertEquals(lower(300).copy(board = None).next(None), Some(Seconds(300)))
    assertEquals(lower(9999999999L).copy(board = Some("abc")).next(None), Some(Seconds(9999999999L)), "強制 sage が効かない板でも短くできる")
  }

  test("Assign は保存された値と比べ、キーが無ければ板と同じ値でも書く") {
    val assign = ThreadSettingChange(Phoebe, Level(1), ChangeRule.Assign, Some("1"))
    assertEquals(assign.next(None), Some(Level(1)))
    assertEquals(assign.next(Some("5")), Some(Level(1)))
    assertEquals(assign.next(Some("1")), None)
  }
}
