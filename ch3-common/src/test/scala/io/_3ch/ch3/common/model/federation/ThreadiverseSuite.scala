package io._3ch.ch3.common.model.federation

import io._3ch.ch3.common.model.BbsSettings

import scala.collection.immutable.ListMap

class ThreadiverseSuite extends munit.FunSuite {
  private def settings(entries: (String, String)*) = BbsSettings(ListMap(entries*))

  test("設定が無ければ federated、空か不正な値なら off") {
    assertEquals(Threadiverse.from(settings()), Threadiverse.Federated)
    assertEquals(Threadiverse.from(settings("THREADIVERSE" -> "")), Threadiverse.Off)
    assertEquals(Threadiverse.from(settings("THREADIVERSE" -> "all")), Threadiverse.Off)
    Threadiverse.values.foreach(mode => assertEquals(Threadiverse.from(settings("THREADIVERSE" -> mode.code)), mode))
  }

  test("受信と配送の向き") {
    assertEquals(
      Threadiverse.values.toVector.map(mode => (mode.code, mode.receives, mode.delivers)),
      Vector(
        ("off", false, false),
        ("federated", true, true),
        ("thread_only", true, true),
        ("inbox_only", true, false),
        ("outbox_only", false, true)
      )
    )
  }

  test("名無しの投稿は allowed のときだけ配送する") {
    assert(!Threadiverse.allowsAnonymous(settings()))
    assert(!Threadiverse.allowsAnonymous(settings("THREADIVERSE_774_POST" -> "")))
    assert(Threadiverse.allowsAnonymous(settings("THREADIVERSE_774_POST" -> "allowed")))
  }
}
