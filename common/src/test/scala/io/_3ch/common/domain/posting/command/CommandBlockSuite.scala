package io._3ch.common.domain.posting.command

import io._3ch.common.domain.posting.command.CommandDirective.{Malformed, Setting}
import munit.FunSuite

class CommandBlockSuite extends FunSuite {
  test("本文先頭の !SETTING:KEY=VALUE と互換の !SETTING:KEY:VALUE を読む") {
    val cases = Seq(
      "!SETTING:BBS_PHOEBE=5" -> List(Setting("BBS_PHOEBE", "5")),
      "!SETTING:BBS_PHOEBE:5" -> List(Setting("BBS_PHOEBE", "5")),
      "!SETTING:BBS_PHOEBE:0<br>解除" -> List(Setting("BBS_PHOEBE", "0")),
      "!SETTING:BBS_PHOEBE:3 よろしく" -> List(Setting("BBS_PHOEBE", "3")),
      "!SETTING:BBS_LIVE=" -> List(Setting("BBS_LIVE", "")),
      "!SETTING:A=b=c:d" -> List(Setting("A", "b=c:d"))
    )
    cases.foreach { case (message, expected) => assertEquals(CommandBlock.parse(message), expected, message) }
  }

  test("半角空白と <br> の連続で区切った語を続けて読み、本文が始まったらやめる") {
    val expected = List(Setting("BBS_PHOEBE", "3"), Setting("BBS_LIVE", "checked"))
    Seq(
      "!SETTING:BBS_PHOEBE=3<br>!SETTING:BBS_LIVE=checked<br><br>スレの説明",
      "!SETTING:BBS_PHOEBE=3 !SETTING:BBS_LIVE:checked",
      "!SETTING:BBS_PHOEBE=3 <br> <br>!SETTING:BBS_LIVE=checked 本文 !SETTING:BBS_FORCE_SAGE=1"
    ).foreach(message => assertEquals(CommandBlock.parse(message), expected, message))
  }

  test("先頭以外・扱わない語・全角の記号はコマンドにしない") {
    Seq(
      "",
      "本文 !SETTING:BBS_LIVE=checked",
      " !SETTING:BBS_LIVE=checked",
      "<br>!SETTING:BBS_LIVE=checked",
      "！SETTING:BBS_LIVE=checked",
      "!setting:BBS_LIVE=checked",
      "!バルサン",
      "!バルサン !SETTING:BBS_LIVE=checked",
      "!live<br>!SETTING:BBS_LIVE=checked",
      "&gt;!SETTING:BBS_LIVE=checked"
    ).foreach(message => assertEquals(CommandBlock.parse(message), Nil, message))
  }

  test("全角空白は語を区切らない") {
    assertEquals(CommandBlock.parse("!SETTING:BBS_LIVE=checked　本文"), List(Setting("BBS_LIVE", "checked　本文")))
  }

  test("キーか区切りを読めない語は Malformed にして続きを読む") {
    Seq("!SETTING:", "!SETTING:=3", "!SETTING:BBS_LIVE", "!SETTING:bbs_phoebe=3", "!SETTING:BBS-LIVE=1")
      .foreach(word => assertEquals(CommandBlock.parse(s"$word !SETTING:A=1"), List(Malformed, Setting("A", "1")), word))
  }

  test("上限の次の 1 語まで読んで止まる") {
    def words(count: Int): String = (1 to count).map(n => s"!SETTING:K$n=1").mkString(" ")
    Seq(10 -> 10, 11 -> 11, 12 -> 11, 5000 -> 11).foreach { case (written, read) =>
      assertEquals(CommandBlock.parse(words(written)).size, read, written.toString)
    }
  }
}
