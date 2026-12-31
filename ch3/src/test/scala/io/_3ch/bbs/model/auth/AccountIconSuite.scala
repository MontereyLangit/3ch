package io._3ch.bbs.model.auth

import munit.FunSuite

import java.util.Base64

class AccountIconSuite extends FunSuite {
  private def png(width: Int, height: Int, length: Int = 64): String = {
    def number(value: Int): Vector[Int] = Vector(24, 16, 8, 0).map(shift => value >>> shift)
    val head = Vector(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) ++ number(13) ++ "IHDR".map(_.toInt) ++ number(width) ++
      number(height)
    Base64.getEncoder.encodeToString(head.padTo(length, 0).map(_.toByte).toArray)
  }

  test("縦横と容量が上限以内のPNGだけを受け付ける") {
    assert(AccountIcon.parse(png(256, 256, AccountIcon.MaxLength)).isDefined)
    assert(AccountIcon.parse(png(1, 1)).isDefined)
    for (
      value <- Seq(
        png(257, 1),
        png(1, 257),
        png(0, 1),
        png(-1, 1),
        png(1, 1, AccountIcon.MaxLength + 1),
        png(1, 1, 24),
        "",
        "@@",
        "R0lGODlh"
      )
    )
      assertEquals(AccountIcon.parse(value), None)
  }

  test("公開する名前はUUIDの形だけにする") {
    assert(AccountIcon.isName("123e4567-e89b-42d3-a456-426614174000"))
    for (name <- Seq("", "../salt", "123E4567-e89b-42d3-a456-426614174000", "123e4567-e89b-42d3-a456-426614174000.png"))
      assert(!AccountIcon.isName(name))
  }
}
