package io._3ch.common.domain.posting.command

import io._3ch.common.domain.BbsSettings
import io._3ch.common.domain.posting.command.ThreadSettingKey.{ForceSage, Live, Phoebe}
import io._3ch.common.domain.posting.command.ThreadSettingValue.{Flag, Level, Seconds}
import munit.FunSuite

class ThreadCommandPolicySuite extends FunSuite {
  private val owner = CommandActor(owner = true, staff = false, lv = 5)
  private val staff = CommandActor(owner = false, staff = true, lv = 0)
  private val both = CommandActor(owner = true, staff = true, lv = 2)
  private val board = BbsSettings.parse("BBS_PHOEBE=1\nBBS_LIVE=\n", "\n")

  private def decide(message: String, actor: CommandActor = owner): CommandOutcome =
    ThreadCommandPolicy.decide(CommandBlock.parse(message), actor, board)
  private def rejected(rejection: CommandRejection): CommandOutcome = CommandOutcome.Rejected(rejection)
  private def changes(values: ThreadSettingChange*): CommandOutcome = CommandOutcome.Changes(values.toList)
  private def phoebe(level: Int, rule: ChangeRule = ChangeRule.Raise) = ThreadSettingChange(Phoebe, Level(level), rule, Some("1"))
  private val live = ThreadSettingChange(Live, Flag(true), ChangeRule.Raise, Some(""))

  test("コマンドが無いか、スレ立て人でも staff でもなければ、不正な語があっても普通の本文にする") {
    val nobody = CommandActor(owner = false, staff = false, lv = 10)
    assertEquals(decide("本文"), CommandOutcome.Ignored)
    Seq("!SETTING:BBS_PHOEBE=3", "!SETTING:", "!SETTING:BBS_SLIP=vvv", "!SETTING:A=1 " * 11)
      .foreach(message => assertEquals(decide(message, nobody), CommandOutcome.Ignored, message))
  }

  test("スレ立て人は書かれた順の変更にし、板の値を添える") {
    assertEquals(
      decide("!SETTING:BBS_LIVE=checked<br>!SETTING:BBS_PHOEBE:3 !SETTING:BBS_FORCE_SAGE=600 本文"),
      changes(live, phoebe(3), ThreadSettingChange(ForceSage, Seconds(600), ChangeRule.Lower, None))
    )
  }

  test("スレ立て人が求める Lv は自分の Lv に切り詰め、staff の BBS_PHOEBE は切り詰めず常に書く") {
    assertEquals(decide("!SETTING:BBS_PHOEBE=9"), changes(phoebe(5)))
    assertEquals(decide("!SETTING:BBS_PHOEBE=9", staff), changes(phoebe(9, ChangeRule.Assign)))
    assertEquals(decide("!SETTING:BBS_PHOEBE=9", both), changes(phoebe(9, ChangeRule.Assign)))
  }

  test("スレ立て人ではない staff は BBS_PHOEBE 以外を変えられず、スレ立て人でもあればスレ立て人の規則を使う") {
    Seq("!SETTING:BBS_LIVE=checked", "!SETTING:BBS_LIVE=xyz")
      .foreach(message => assertEquals(decide(message, staff), rejected(CommandRejection.StaffUnavailable(Live)), message))
    assertEquals(decide("!SETTING:BBS_FORCE_SAGE=1", staff), rejected(CommandRejection.StaffUnavailable(ForceSage)))
    assertEquals(decide("!SETTING:BBS_LIVE=checked", both), changes(live))
  }

  test("載せていないキー・不正な値・書き方の誤りは、正しい語が混ざっていても全体を拒否する") {
    val cases = Seq(
      "!SETTING:BBS_PHOEBE=3 !SETTING:BBS_FOO=1" -> CommandRejection.UnknownSetting("BBS_FOO"),
      "!SETTING:BBS_LIVE=checked !SETTING:BBS_PHOEBE=11" -> CommandRejection.InvalidValue(Phoebe, "11"),
      "!SETTING:BBS_PHOEBE:3abc" -> CommandRejection.InvalidValue(Phoebe, "3abc"),
      "!SETTING:BBS_LIVE=checked !SETTING:" -> CommandRejection.Malformed,
      "!SETTING:BBS_SLIP=1" -> CommandRejection.UnknownSetting("BBS_SLIP"),
      "!SETTING:BBS_ID_RESET=0" -> CommandRejection.UnknownSetting("BBS_ID_RESET")
    )
    cases.foreach { case (message, expected) => assertEquals(decide(message), rejected(expected), message) }
  }

  test("数の上限を最初に見て、次に書かれた順の最初の誤り、最後に食い違いを見る") {
    val ten = List.fill(10)("!SETTING:BBS_LIVE=checked").mkString(" ")
    assertEquals(decide(ten), changes(live))
    assertEquals(decide(s"!SETTING: $ten"), rejected(CommandRejection.TooMany))
    assertEquals(decide("!SETTING:BBS_PHOEBE=x !SETTING:"), rejected(CommandRejection.InvalidValue(Phoebe, "x")))
    assertEquals(decide("!SETTING:BBS_PHOEBE=3 !SETTING:BBS_PHOEBE=5 !SETTING:X=1"), rejected(CommandRejection.UnknownSetting("X")))
    assertEquals(decide("!SETTING:BBS_LIVE=checked !SETTING:X=1", staff), rejected(CommandRejection.StaffUnavailable(Live)))
    assertEquals(decide("!SETTING:X=1 !SETTING:BBS_LIVE=checked", staff), rejected(CommandRejection.UnknownSetting("X")))
  }

  test("同じキーの同じ値は 1 つにまとめ、異なる値は拒否する。Lv は切り詰めた後の値で比べる") {
    assertEquals(decide("!SETTING:BBS_PHOEBE=3 !SETTING:BBS_PHOEBE:03"), changes(phoebe(3)))
    assertEquals(
      decide("!SETTING:BBS_PHOEBE=3 !SETTING:BBS_LIVE=checked !SETTING:BBS_PHOEBE=5"),
      rejected(CommandRejection.Conflict(Phoebe))
    )
    assertEquals(decide("!SETTING:BBS_PHOEBE=3 !SETTING:BBS_PHOEBE=2", owner.copy(lv = 2)), changes(phoebe(2)))
  }
}
