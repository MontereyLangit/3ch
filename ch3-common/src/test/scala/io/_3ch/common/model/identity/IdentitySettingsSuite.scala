package io._3ch.common.model.identity

import io._3ch.common.model.BbsSettings
import munit.FunSuite

class IdentitySettingsSuite extends FunSuite {
  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  test("BBS_SLIP を読み、未設定と知らない値は vvv にする") {
    import SlipMode.*
    Seq(
      "" -> Vvv,
      "BBS_SLIP=" -> Vvv,
      "BBS_SLIP=vvvvvv" -> Vvv,
      "BBS_SLIP=none" -> Hidden,
      "BBS_SLIP=off" -> Hidden,
      "BBS_SLIP=checked" -> Checked,
      "BBS_SLIP=verbose" -> Verbose,
      "BBS_SLIP=vvv" -> Vvv,
      "BBS_SLIP=vvvv" -> Vvvv,
      "BBS_SLIP=vvvvv" -> Vvvvv,
      "BBS_ID_SHIKIBETSU=raw" -> Vvv
    ).foreach((text, mode) => assertEquals(SlipMode.from(settings(text)), mode, text))
    assertEquals(SlipMode.values.toSeq.map(_.tailLength), Seq(0, 1, 2, 2, 2, 2))
  }

  test("BBS_ID は日数で、none と 0 は非表示、不正な値は7日にする") {
    Seq(
      "" -> Some(7),
      "BBS_ID=none" -> None,
      "BBS_ID=off" -> None,
      "BBS_ID=0" -> None,
      "BBS_ID=1" -> Some(1),
      "BBS_ID=30" -> Some(30),
      "BBS_ID=-1" -> Some(7),
      "BBS_ID=checked" -> Some(7),
      "BBS_ID=99999999999" -> Some(7)
    ).foreach((text, days) => assertEquals(IdPeriod.days(settings(text)), days, text))
  }

  test("期間は日本時間の0時に変わる") {
    assertEquals(IdPeriod.window(53999, 1), 0L)
    assertEquals(IdPeriod.window(54000, 1), 1L)
    assertEquals(IdPeriod.window(54000 + 86400L * 5, 7), 0L)
    assertEquals(IdPeriod.window(54000 + 86400L * 6, 7), 1L)
  }
}
