package io._3ch.bbs.domain.posting

import munit.FunSuite

class NusiMarkSuite extends FunSuite {
  private val owner = ThreadOwner("ip1", "shiki1", "acc1")

  private def applies(
      cap: Boolean = false,
      noNusi: Boolean = false,
      boardDisabled: Boolean = false,
      threadDisabled: Boolean = false,
      creating: Boolean = false,
      stored: Option[ThreadOwner] = Some(owner),
      accountHash: String = "acc1"
  ): Boolean =
    NusiMark.applies(cap, noNusi, boardDisabled, threadDisabled, creating, stored, accountHash)

  test("返信はスレ主のアカウントなら付く") {
    assert(applies())
  }

  test("別のアカウントと未認証の返信には付かない") {
    assert(!applies(accountHash = "acc2"))
    assert(!applies(accountHash = ""))
    assert(!applies(stored = Some(ThreadOwner("ip1", "shiki1", "")), accountHash = ""))
  }

  test("スレ立て (>>1) はアカウントが無くても付き、!no と無効化の設定に従う") {
    assert(applies(creating = true, accountHash = ""))
    assert(!applies(creating = true, noNusi = true))
    assert(!applies(creating = true, boardDisabled = true))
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
