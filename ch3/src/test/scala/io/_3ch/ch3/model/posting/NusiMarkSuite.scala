package io._3ch.ch3.model.posting

import munit.FunSuite

class NusiMarkSuite extends FunSuite {
  private val owner = ThreadOwner("ip1", "shiki1", "acc1")
  private val sameAccount = ThreadOwner("ip2", "", "acc1")
  private val stranger = ThreadOwner("ip1", "shiki1", "acc2")

  private def applies(
      cap: Boolean = false,
      noNusi: Boolean = false,
      boardDisabled: Boolean = false,
      threadDisabled: Boolean = false,
      stored: Option[ThreadOwner] = Some(owner),
      poster: ThreadOwner = sameAccount
  ): Boolean =
    NusiMark.applies(cap, noNusi, boardDisabled, threadDisabled, stored, poster)

  test("返信・owner一致なら付く") {
    assert(applies())
  }

  test("owner と一致しなければ付かない") {
    assert(!applies(poster = stranger))
  }

  test("キャップには付かない") {
    assert(!applies(cap = true))
  }

  test("!no があれば付かない") {
    assert(!applies(noNusi = true))
  }

  test("板設定またはスレ設定で無効なら付かない") {
    assert(!applies(boardDisabled = true))
    assert(!applies(threadDisabled = true))
  }

  test("owner の無いスレには付かない") {
    assert(!applies(stored = None))
  }

  test("接尾辞は識別子と同じく細字の (主)") {
    assertEquals(NusiMark.suffix, " </b>(主)<b>")
  }
}
