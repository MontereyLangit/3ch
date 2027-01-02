package io._3ch.ch3.model.posting

import munit.FunSuite

class PostingUserSuite extends FunSuite {
  private val alice = Some(PostingUser("aid1", "alice"))

  test("認証済で !id 指定なら ID:@ユーザー名 を返す") {
    assertEquals(PostingUser.publicId(alice, showId = true, cap = false), Some("ID:@alice"))
  }

  test("未認証・キャップ・指定なしは無し") {
    assertEquals(PostingUser.publicId(None, showId = true, cap = false), None)
    assertEquals(PostingUser.publicId(alice, showId = true, cap = true), None)
    assertEquals(PostingUser.publicId(alice, showId = false, cap = false), None)
  }

  test("ユーザー名の & < > \" ' はエスケープする") {
    assertEquals(
      PostingUser.publicId(Some(PostingUser("k", "<a&\"b'>")), showId = true, cap = false),
      Some("ID:@&lt;a&amp;&quot;b&apos;&gt;")
    )
  }
}
