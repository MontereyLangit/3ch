package io._3ch.bbs.model.posting

import io._3ch.common.model.BbsSettings
import munit.FunSuite

class IdentityDisclosureSuite extends FunSuite {
  test("スレの設定で AS 番号と地域を出す方式に変えた場合だけ告知する") {
    def required(board: String, effective: String): Boolean =
      IdentityDisclosure.required(BbsSettings.parse(board, "\n"), BbsSettings.parse(effective, "\n"))
    assert(required("", "BBS_SLIP=vvvv"))
    assert(required("BBS_SLIP=none", "BBS_SLIP=vvvv"))
    assert(!required("BBS_SLIP=vvvv", "BBS_SLIP=vvvv"), "板の設定どおりなら告知しない")
    Seq("", "BBS_SLIP=none", "BBS_SLIP=vvv", "BBS_SLIP=vvvvv").foreach(setting => assert(!required("", setting), setting))
  }
}
