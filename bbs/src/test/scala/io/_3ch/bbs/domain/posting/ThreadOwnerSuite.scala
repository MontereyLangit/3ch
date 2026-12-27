package io._3ch.bbs.domain.posting

import munit.FunSuite

class ThreadOwnerSuite extends FunSuite {
  private val owner = ThreadOwner("ip1", "shiki1", "acc1")

  test("スレ立て人の照合はアカウントだけを見て、空同士は一致としない") {
    assert(owner.ownedBy("acc1"))
    assert(!owner.ownedBy("ip1"))
    assert(!owner.ownedBy("shiki1"))
    assert(!ThreadOwner("ip1", "shiki1", "").ownedBy(""))
  }
}
