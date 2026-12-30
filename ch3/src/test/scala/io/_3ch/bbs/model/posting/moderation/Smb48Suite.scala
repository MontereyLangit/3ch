package io._3ch.bbs.model.posting.moderation

import munit.FunSuite

class Smb48Suite extends FunSuite {
  import Smb48.*

  test("初投稿と無効時には待たない") {
    assertEquals(remaining(None, 1000L, 10), None)
    assertEquals(remaining(Some(1000L), 1000L, 0), None)
  }

  test("待ち秒数を切り上げ、期限ちょうどで解除する") {
    assertEquals(remaining(Some(1000L), 999L, 10), Some(10))
    assertEquals(remaining(Some(1000L), 10999L, 10), Some(1))
    assertEquals(remaining(Some(1000L), 11000L, 10), None)
    assertEquals(remaining(Some(1000L), 11001L, 10), None)
  }
}
