package io._3ch.ch3.model.posting

import io._3ch.ch3.common.model.BbsSubjects

import munit.FunSuite
import io._3ch.ch3.model.posting.GlobalThread.Kind

class GlobalThreadSuite extends FunSuite {
  test("kindOf: 先頭3桁で 924 / 900 を判定し、それ以外は None") {
    assertEquals(GlobalThread.kindOf("9241700000"), Some(Kind.CapOnly))
    assertEquals(GlobalThread.kindOf("9001700000"), Some(Kind.Open))
    assertEquals(GlobalThread.kindOf("1700000000"), None)
    assertEquals(GlobalThread.kindOf(""), None)
  }

  test("command: 本文先頭の !924 / !900 を読み、直後の空白と<br>を除く") {
    assertEquals(GlobalThread.command("!924 本文"), Some((Kind.CapOnly, "本文")))
    assertEquals(GlobalThread.command("!900<br> <br>本文<br>次"), Some((Kind.Open, "本文<br>次")))
    assertEquals(GlobalThread.command("!924"), Some((Kind.CapOnly, "")))
    assertEquals(GlobalThread.command("!9240 本文"), None)
    assertEquals(GlobalThread.command(" !924 本文"), None)
    assertEquals(GlobalThread.command("本文"), None)
  }

  test("key: unixtime の先頭3桁を接頭辞に置き換える") {
    assertEquals(GlobalThread.key(Kind.CapOnly, "1700000000"), "9240000000")
    assertEquals(GlobalThread.key(Kind.Open, "1761990123"), "9001990123")
  }

  test("canPost: 924 は★のみ、900 は誰でも") {
    assertEquals(GlobalThread.canPost(Kind.CapOnly, cap = true), true)
    assertEquals(GlobalThread.canPost(Kind.CapOnly, cap = false), false)
    assertEquals(GlobalThread.canPost(Kind.Open, cap = false), true)
  }

  test("投稿の拒否理由はスレ立てと返信を区別し、作成制限を先に返す") {
    for (key <- List("9240000000", "9000000000")) {
      assertEquals(GlobalThread.postingError(key, creatingThread = true, cap = false), Some(PostingError.GlobalThreadCreateCapOnly))
      assertEquals(GlobalThread.postingError(key, creatingThread = true, cap = true), None)
      assertEquals(GlobalThread.postingError(key, creatingThread = false, cap = true), None)
    }
    assertEquals(GlobalThread.postingError("9240000000", creatingThread = false, cap = false), Some(PostingError.GlobalThreadCapOnly))
    assertEquals(GlobalThread.postingError("9000000000", creatingThread = false, cap = false), None)
    assertEquals(GlobalThread.postingError("1700000000", creatingThread = true, cap = false), None)
  }

  test("mergeSubject: 924 → 900 → 板固有の順で、各群の並びは保つ") {
    val global = BbsSubjects.create("9000000003.dat<>c (1)\n9240000002.dat<>b (5)\n9000000001.dat<>a (2)\n9240000000.dat<>z (1)")
    val own = BbsSubjects.create("1800000010.dat<>own1 (3)\n9240000002.dat<>dup (1)\n1700000000.dat<>own2 (1)")
    val none = BbsSubjects(Nil)
    def titles(subjects: BbsSubjects): List[String] = subjects.value.map(_.title.value)
    assertEquals(titles(GlobalThread.mergeSubject(global, own)), List("b", "z", "c", "a", "own1", "own2"))
    assertEquals(titles(GlobalThread.mergeSubject(none, own)), List("own1", "own2"))
    assertEquals(titles(GlobalThread.mergeSubject(global, none)), List("b", "z", "c", "a"))
  }
}
