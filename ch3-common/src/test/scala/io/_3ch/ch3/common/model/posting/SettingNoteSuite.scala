package io._3ch.ch3.common.model.posting

import io._3ch.ch3.common.model.BbsSettings
import munit.FunSuite

class SettingNoteSuite extends FunSuite {
  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  test("変わった設定だけを赤文字で足し、区切り線は最初だけ入れる") {
    val before = settings("A=1\nB=2")
    val after = settings("A=1\nB=3\nC=")
    val first = SettingNote.append(before, after, 12, "本文 &lt;hr&gt;")
    assertEquals(first, "<hr><font color=\"red\">※設定変更 &gt;&gt;12 B=3 <br> ※設定変更 &gt;&gt;12 C=</font>")
    assertEquals(
      SettingNote.append(after, settings("A=1\nB=4\nC="), 13, "本文" + first),
      " <br> <font color=\"red\">※設定変更 &gt;&gt;13 B=4</font>"
    )
    assertEquals(SettingNote.append(before, before, 12, "本文"), "")
  }

  test("本文と変更内容を分ける") {
    val note = "<hr><font color=\"red\">変更1</font> <br> <font color=\"red\">変更2</font>"
    assertEquals(SettingNote.split("本文 <br> 2行目" + note), ("本文 <br> 2行目", note))
    assertEquals(SettingNote.split("本文 &lt;hr&gt;"), ("本文 &lt;hr&gt;", ""))
  }

  test("追記は、区切り線を最初だけ入れて足す") {
    assertEquals(SettingNote.add("次スレ", 5, "本文"), "<hr>※追記 &gt;&gt;5 <br> 次スレ")
    assertEquals(SettingNote.add("次スレ", 6, "本文<hr>前の追記"), " <br> ※追記 &gt;&gt;6 <br> 次スレ")
  }
}
