package io._3ch.ch3.model.posting

import munit.FunSuite

class ThreadOwnerSuite extends FunSuite {
  private val owner = ThreadOwner("ip1", "shiki1", "acc1")

  test("内部アカウントIDのみで照合する") {
    assert(!owner.matches(ThreadOwner("ip1", "x", "y")))
    assert(!owner.matches(ThreadOwner("x", "shiki1", "y")))
    assert(owner.matches(ThreadOwner("x", "y", "acc1")))
    assert(!ThreadOwner("ip1", "shiki1", "").matches(owner))
    assert(!ThreadOwner("ip1", "shiki1", " ").matches(ThreadOwner("ip1", "shiki1", " ")))
  }

  test("どれも一致しなければ false") {
    assert(!owner.matches(ThreadOwner("x", "y", "z")))
  }

  test("空の項目同士は一致とみなさない") {
    assert(!ThreadOwner("", "", "").matches(ThreadOwner("", "", "")))
    assert(!ThreadOwner("ip1", "", "").matches(ThreadOwner("x", "", "")))
    assert(!ThreadOwner("ip1", "", "acc1").matches(ThreadOwner("x", "", "y")))
  }

  test("保存側が空でも投稿者側の空と一致しない") {
    assert(!ThreadOwner("", "", "acc1").matches(ThreadOwner("ip9", "", "")))
  }
}
