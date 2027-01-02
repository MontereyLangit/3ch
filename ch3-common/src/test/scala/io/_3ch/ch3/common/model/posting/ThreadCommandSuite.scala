package io._3ch.ch3.common.model.posting

import io._3ch.ch3.common.model.BbsSettings
import io._3ch.ch3.common.model.posting.ThreadCommand.{applyTo, parse, Add, Balsan, IdChange, Setting, Stop}
import munit.FunSuite

class ThreadCommandSuite extends FunSuite {
  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  test("新旧の形式で任意の設定名と値を読む") {
    Seq(
      "!SETTING:BBS_PHOEBE=5<br>本文" -> Setting("BBS_PHOEBE", "5"),
      "!SETTING:BBS_PHOEBE:0<br>解除" -> Setting("BBS_PHOEBE", "0"),
      "!SETTING:BBS_PHOEBE=10 本文" -> Setting("BBS_PHOEBE", "10"),
      "!SETTING:BBS_LIVE=checked" -> Setting("BBS_LIVE", "checked"),
      "!SETTING:BBS_LIVE=" -> Setting("BBS_LIVE", ""),
      "!SETTING:BBS_FR_LEVEL:off " -> Setting("BBS_FR_LEVEL", "off"),
      "!SETTING:timecount=5" -> Setting("timecount", "5"),
      "!SETTING:X:a=b:c d" -> Setting("X", "a=b:c d")
    ).foreach { case (message, command) => assertEquals(parse(message), List(command), message) }
    Seq("!バルサン", "!バルサン<br>荒らしが来たので", "!バルサン よろしく")
      .foreach(message => assertEquals(parse(message), List(Balsan), message))
  }

  test("先頭に続く行をすべて読み、コマンドでない行で終える") {
    assertEquals(
      parse("!SETTING:BBS_LIVE=checked<br>!バルサン<br>!SETTING:X:1<br><br>!SETTING:Y=2"),
      List(Setting("BBS_LIVE", "checked"), Balsan, Setting("X", "1"))
    )
  }

  test("先頭以外、語の途中、不正な書式や値はコマンドにしない") {
    Seq(
      "",
      "本文 !バルサン",
      "本文<br>!SETTING:BBS_LIVE=checked",
      " !バルサン",
      "!バルサンです",
      "！バルサン",
      "!setting:BBS_PHOEBE=3",
      "!SETTING:",
      "!SETTING:BBS_LIVE",
      "!SETTING:=1",
      "!SETTING:名前=1",
      "!SETTING:BBS_PHOEBE=",
      "!SETTING:BBS_PHOEBE==1",
      "!SETTING:BBS_PHOEBE=11",
      "!SETTING:BBS_PHOEBE:-1",
      "!SETTING:BBS_PHOEBE:3x",
      "!SETTING:BBS_PHOEBE:100",
      "!SETTING:BBS_LIVE=checked<br>!SETTING:BBS_PHOEBE=11"
    ).foreach(message => assertEquals(parse(message), Nil, message))
  }

  test("!stop と !idchange は1行、!add は残りの本文すべてを読む") {
    assertEquals(parse("!stop<br>!idchange 今日から<br>本文"), List(Stop, IdChange))
    assertEquals(
      parse("!SETTING:X=1<br>!add 次スレ<br><br>!stop<br>"),
      List(Setting("X", "1"), Add("次スレ<br><br>!stop")),
      "!add より後の行はコマンドにしない"
    )
    assertEquals(parse("!add<br>2行目"), List(Add("2行目")))
    Seq("!stopped", "!STOP", "!address 1", "!add次スレ", "!idchanged", "本文<br>!stop", "!stop<br>!add", "!add <br> ")
      .foreach(message => assertEquals(parse(message), Nil, message))
  }

  test("!idchange だけがスレ設定を変える") {
    assertEquals(applyTo(List(Stop, Add("文")), settings("X=1"), 0), settings("X=1"))
    assertEquals(applyTo(List(IdChange), settings("X=1"), 0).toString, "X=1\nBBS_IDCHANGE=checked\n")
  }

  test("名無しの名前でキャップとトリップの印を偽装できない") {
    assertEquals(parse("!SETTING:BBS_NONAME_NAME=管理人 ★◆"), List(Setting("BBS_NONAME_NAME", "管理人 ☆◇")))
    Seq("&#9733;", "&#x2605;", "&#x25C6;").foreach(mark => assertEquals(parse("!SETTING:BBS_NONAME_NAME=" + mark), Nil, mark))
  }

  test("書かれた順に適用し、値の引き下げも認める") {
    val changed = applyTo(parse("!SETTING:BBS_PHOEBE=1<br>!SETTING:X=1<br>!SETTING:X=2"), settings("BBS_PHOEBE=5\nY=3"), 0)
    assertEquals(changed.toString, "BBS_PHOEBE=1\nY=3\nX=2\n")
  }

  test("!バルサン は3未満のときだけ上げ、スレの値が無いか不正なら板の値と比べる") {
    def level(text: String, board: Int): Option[String] = applyTo(List(Balsan), settings(text), board).get("BBS_PHOEBE")
    assertEquals(level("", 0), Some("3"))
    assertEquals(level("", 5), None)
    assertEquals(level("BBS_PHOEBE=2", 5), Some("3"))
    assertEquals(level("BBS_PHOEBE=5", 0), Some("5"))
    assertEquals(level("BBS_PHOEBE=abc", 0), Some("3"))
  }
}
