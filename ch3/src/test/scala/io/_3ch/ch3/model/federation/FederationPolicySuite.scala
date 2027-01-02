package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.ActorType
import io._3ch.ch3.model.federation.FederationTestKit.*
import io._3ch.ch3.common.model.BbsSettings

import scala.collection.immutable.ListMap

class FederationPolicySuite extends munit.FunSuite {
  private def settings(entries: (String, String)*) = BbsSettings(ListMap(entries*))
  private def author(
      settings: BbsSettings,
      mail: String = "",
      registered: Boolean = true,
      showId: Boolean = true,
      cap: Boolean = false
  ) = FederationPolicy.authorType(settings, mail, registered, showId, cap)

  test("登録済みで!idの投稿だけを公開Actorで配送する") {
    assertEquals(author(settings()), Some(ActorType.Public))
    assertEquals(author(settings(), registered = false), None)
    assertEquals(author(settings(), cap = true), None)
    assertEquals(author(settings("THREADIVERSE" -> "inbox_only")), None)
  }

  test("sageの投稿は設定によらず配送しない") {
    assertEquals(author(settings("THREADIVERSE_774_POST" -> "allowed"), mail = "sage", showId = false), None)
    assertEquals(Seq("sage", "SAGE", "foo sage").map(mail => author(settings(), mail = mail)), Seq(None, None, None))
    assertEquals(author(settings(), mail = "nosage"), Some(ActorType.Public))
  }

  test("名無しの投稿は許可した板だけ匿名Actorで配送する") {
    assertEquals(author(settings(), showId = false), None)
    assertEquals(author(settings("THREADIVERSE_774_POST" -> "allowed"), showId = false), Some(ActorType.BoardAnonymous))
    assertEquals(author(settings("THREADIVERSE_774_POST" -> "allowed"), registered = false, showId = false), None)
  }

  test("thread_onlyは題名の無いスレ立てを受け付けない") {
    val alice = remoteActor("alice")
    val untitled = note(alice, "https://remote.example/1", "x")
    val threadOnly = settings("THREADIVERSE" -> "thread_only")
    assert(FederationPolicy.accepts(settings(), untitled))
    assert(!FederationPolicy.accepts(threadOnly, untitled))
    assert(FederationPolicy.accepts(threadOnly, untitled.copy(title = Some("題名"))))
    assert(FederationPolicy.accepts(threadOnly, untitled.copy(inReplyTo = Some("https://3ch.example/1"))))
    assert(!FederationPolicy.accepts(settings("THREADIVERSE" -> "outbox_only"), untitled))
    assert(!FederationPolicy.accepts(settings("BBS_HEISA" -> "checked"), untitled))
  }

  test("通信先は、ドットのあるホスト名のhttpsだけ") {
    assert(RemoteUrl.isFetchable("https://remote.example/users/a?b=1", site))
    Seq(
      "http://remote.example/",
      "https://localhost/",
      "https://127.0.0.1/",
      "https://3ch.example/",
      "https://user@remote.example/",
      "https://remote.example\\@evil.example/",
      "https://[::1]/",
      "ftp://remote.example/"
    ).foreach(url => assert(!RemoteUrl.isFetchable(url, site), url))
  }
}
