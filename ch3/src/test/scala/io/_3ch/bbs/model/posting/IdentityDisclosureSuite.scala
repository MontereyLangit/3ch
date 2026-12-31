package io._3ch.bbs.model.posting

import io._3ch.common.model.BbsSettings
import munit.FunSuite

class IdentityDisclosureSuite extends FunSuite {
  private def required(board: String, effective: String): Option[String] = {
    def settings(value: String): BbsSettings = BbsSettings.parse(value, "\n")
    IdentityDisclosure.required(settings(board), settings(effective)).map(_.value)
  }

  test("スレの設定で地域かAS番号を出す方式に変えた場合だけ告知する") {
    Seq("raw", "ken", "city", "as").foreach { mode =>
      val setting = s"BBS_ID_SHIKIBETSU=$mode"
      assertEquals(required("", setting), Some(mode))
      assertEquals(required(setting, setting), None, "板の設定どおりなら告知しない")
    }
    assertEquals(required("BBS_ID_SHIKIBETSU=ken", "BBS_ID_SHIKIBETSU=raw"), Some("raw"))
    Seq("", "BBS_ID_SHIKIBETSU=checked", "BBS_ID_SHIKIBETSU=unknown", "BBS_ID_SHIKIBETSU=")
      .foreach(setting => assertEquals(required("BBS_ID_SHIKIBETSU=raw", setting), None, setting))
  }
}
