package io._3ch.codegen

/** #23 の検証用。次のコミットで取り消す */
class TmpCiFailureSuite extends munit.FunSuite {
  test("intentional failure") {
    assertEquals(1, 2)
  }
}
