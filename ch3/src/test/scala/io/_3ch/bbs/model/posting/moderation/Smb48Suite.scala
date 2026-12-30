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

  test("板の投稿枠と全板の最終時刻の新しい方から計算し、Samba24は重ねない") {
    val config = PostRateLimit.BoardSettings(0, 0, 60, 0, PostRateKey.defaults, smb48 = 10, accountLastPosted = Some(1000L))
    val poster = PostRateIdentity(aid = "a")
    val slots = Seq(PostRateLimit.Entry(2.0, poster))
    assertEquals(PostRateLimit.checkBoard(config, Nil, poster, 10.999), Some(PostRateRejection.SmbWait(1)))
    assertEquals(PostRateLimit.checkBoard(config, slots, poster, 11.0), Some(PostRateRejection.SmbWait(1)))
    assertEquals(PostRateLimit.checkBoard(config, slots, poster, 12.0), None)
    assertEquals(PostRateLimit.checkBoard(config, slots, PostRateIdentity(aid = "b"), 11.0), None)
  }
}
