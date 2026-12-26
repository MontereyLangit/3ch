package io._3ch.common.domain.posting.command

import io._3ch.common.domain.posting.command.ThreadSettingKey.{ForceSage, Live, Phoebe}
import io._3ch.common.domain.posting.command.ThreadSettingValue.{Flag, Level, Seconds}
import munit.FunSuite

class ThreadSettingRegistrySuite extends FunSuite {
  test("値の境界を検証し、保存する文字列は区切りを含まない正規の形にする") {
    val cases = Seq(
      (Phoebe, "0", Some(Level(0))),
      (Phoebe, "10", Some(Level(10))),
      (Phoebe, "03", Some(Level(3))),
      (Phoebe, "11", None),
      (Phoebe, "-1", None),
      (Phoebe, "003", None),
      (Phoebe, "3x", None),
      (Phoebe, "３", None),
      (Phoebe, "", None),
      (Live, "checked", Some(Flag(true))),
      (Live, "", Some(Flag(false))),
      (Live, "1", None),
      (Live, "on", None),
      (Live, "CHECKED", None),
      (ForceSage, "0", Some(Seconds(0))),
      (ForceSage, "9999999999", Some(Seconds(9999999999L))),
      (ForceSage, "10000000000", None),
      (ForceSage, "12abc", None),
      (ForceSage, "", None)
    )
    cases.foreach { case (key, raw, expected) => assertEquals(ThreadSettingRegistry.parseValue(key, raw), expected, s"$key=$raw") }
    assertEquals(List(Level(3), Flag(true), Flag(false), Seconds(600)).map(_.encoded), List("3", "checked", "", "600"))
  }

  test("載せていないキーは引けず、大文字小文字を区別する") {
    ThreadSettingKey.values.foreach(key => assertEquals(ThreadSettingRegistry.key(key.name), Some(key)))
    Seq("bbs_live", "BBS_SLIP", "BBS_ASN_NICKNAMES", "BBS_ID", "BBS_ID_RESET", "BBS_FR_LEVEL", "BBS_RENTOU_PASS", "")
      .foreach(name => assertEquals(ThreadSettingRegistry.key(name), None, name))
  }

  test("BBS_PHOEBE は板とスレの高いほう、BBS_LIVE はスレの値を優先する") {
    val phoebe =
      Seq((None, None, 0), (Some("5"), Some("3"), 5), (Some("3"), Some("5"), 5), (Some("4"), None, 4), (Some("x"), Some("03"), 3))
    phoebe.foreach { case (board, thread, expected) =>
      assertEquals(ThreadSettingRegistry.effective(Phoebe, board, thread), Level(expected))
    }
    val live = Seq(
      (None, None, false),
      (Some("checked"), None, true),
      (Some("checked"), Some(""), false),
      (None, Some("checked"), true),
      (None, Some("1"), false)
    )
    live.foreach { case (board, thread, expected) => assertEquals(ThreadSettingRegistry.effective(Live, board, thread), Flag(expected)) }
  }

  test("BBS_FORCE_SAGE は板とスレの有効な値の短いほうで、数でない値は無いものとする") {
    val never = Long.MaxValue
    val cases = Seq(
      (None, None, 9999999999L),
      (Some(""), Some(""), 9999999999L),
      (Some("600"), Some("3600"), 600L),
      (Some("3600"), Some("600"), 600L),
      (Some("600"), Some(""), 600L),
      (Some("600"), None, 600L),
      (Some("abc"), Some("600"), 600L),
      (Some("600"), Some("abc"), 600L),
      (Some("abc"), Some("xyz"), never),
      (Some("abc"), None, never),
      (Some("12abc"), None, 12L)
    )
    cases.foreach { case (board, thread, expected) =>
      assertEquals(ThreadSettingRegistry.forceSageSeconds(board, thread), expected, s"$board $thread")
    }
  }

  test("ボタンの文字列は、それぞれ正しいコマンド 1 つとして読める") {
    assertEquals(ThreadSettingRegistry.helpers.map(_.label), List("Lv3以上限定", "実況"))
    ThreadSettingRegistry.helpers.foreach { helper =>
      val parsed = CommandBlock.parse(helper.text).collect { case CommandDirective.Setting(name, value) =>
        ThreadSettingRegistry.key(name).flatMap(ThreadSettingRegistry.parseValue(_, value))
      }
      assertEquals(parsed.map(_.isDefined), List(true), helper.text)
    }
  }
}
