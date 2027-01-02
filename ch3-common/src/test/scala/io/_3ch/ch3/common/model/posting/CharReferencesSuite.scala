package io._3ch.ch3.common.model.posting

import munit.FunSuite

/** 数値文字参照の形と、使えない番号の境界を確かめる */
class CharReferencesSuite extends FunSuite {
  private def references(code: Int): Seq[String] = {
    val hex = code.toHexString
    Seq(s"&#$code;", s"&#0000000000$code;", s"&#x$hex;", s"&#X${hex.toUpperCase};", s"&#x0000000000$hex;")
  }

  private def check(codes: Seq[Int], forbidden: Boolean): Unit =
    codes.flatMap(references).foreach(text => assertEquals(CharReferences.hasForbidden(s"前${text}後"), forbidden, text))

  test("制御文字・行区切り・サロゲート・範囲外を指す参照は、10 進・16 進・先頭の 0 によらず使えない") {
    check(Seq(0, 9, 0xb, 0xc, 0xe, 0x1f, 0x7f, 0x85, 0x9f, 0x2028, 0x2029, 0xd800, 0xdfff, 0x110000), forbidden = true)
  }

  test("改行（LF・CR）とその前後の番号、絵文字・AA の空白・HTML の特殊文字の参照は使える") {
    check(
      Seq(0xa, 0xd, 0x20, 0x26, 0x3c, 0x7e, 0xa0, 0x2002, 0x2027, 0x202a, 0x2605, 0x25c6, 0xd7ff, 0xe000, 0x1f600, 0x10ffff),
      forbidden = false
    )
  }

  test("桁数が非常に多い参照も使えない") {
    assert(CharReferences.hasForbidden("&#" + "9" * 100000 + ";"))
    assert(CharReferences.hasForbidden("&#x" + "f" * 100000 + ";"))
    assert(CharReferences.hasForbidden("&#" + "0" * 100000 + ";"))
  }

  test("使える参照の後にある使えない参照も見つける") {
    assert(CharReferences.hasForbidden("&#128512;&#160;&#11;"))
  }

  test("正しい形でない参照は数えない") {
    Seq("&#11", "&#11a;", "&#xg;", "&#x;", "&#;", "&#zz;", "&# 11;", "&amp;#11;", "#11;").foreach { text =>
      assert(!CharReferences.hasForbidden(text), text)
    }
  }

  test("★ と ◆ の参照だけを名前欄の印とみなす") {
    Seq(0x2605, 0x25c6).flatMap(references).foreach(text => assert(CharReferences.hasNameMark("名" + text), text))
    Seq(0x2604, 0x2606, 0x25c5, 0x25c7, 0x1f600).flatMap(references).foreach(text => assert(!CharReferences.hasNameMark(text), text))
    assert(!CharReferences.hasNameMark("★◆&#9733"))
    assert(!CharReferences.hasNameMark("&#99999999999999999999;"))
  }
}
