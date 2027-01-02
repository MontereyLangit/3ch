package io._3ch.ch3.common.util

import munit.FunSuite

class Md5Suite extends FunSuite {
  test("RFC 1321 の例と、ブロックの境界をまたぐ長さで一致する") {
    val cases = Seq(
      "" -> "d41d8cd98f00b204e9800998ecf8427e",
      "abc" -> "900150983cd24fb0d6963f7d28e17f72",
      "message digest" -> "f96b697d7cb7938d525a2f31aaf161d0",
      "1234567890" * 8 -> "57edf4a22be3c955ac49da2e2107b67a",
      "a" * 55 -> "ef1772b6dff9a122358552954ad0df65",
      "a" * 56 -> "3b0c8ac703f828b04c6c197006d17218",
      "a" * 64 -> "014842d480b571495a4a0363793f7367",
      "日本語" -> "00110af8b4393ef3f72c50be5b332bec"
    )
    cases.foreach((text, hash) => assertEquals(Md5.hex(text), hash, text))
  }
}
