package io._3ch.ch3.model.federation

import io._3ch.ch3.model.federation.FederationTestKit.*

class ImportedPostSuite extends munit.FunSuite {
  private val thread = ImportedPost.Layout("bbs_news", 64, 64, None, starred = false, isOwnerHost = true)
  private val alice = remoteActor("alice", display = Some("Alice"))
  private def convert(content: String, title: Option[String] = None, layout: ImportedPost.Layout = thread) =
    ImportedPost.convert(note(alice, "https://remote.example/1", content, title), alice, layout)

  test("題名の無いスレ立ては本文の最初の行を題名にする") {
    val post = convert("<p>@bbs_news@3ch.example 最初の行</p><p>続き</p>").get
    assertEquals((post.name, post.subject, post.id), ("Alice", "最初の行", "ID:@alice@remote.example"))
    assert(!post.message.contains("@bbs_news"), post.message)
  }

  test("題名があればそれを使い、HTMLとdatの区切りを無害にする") {
    val post = convert("<p>&lt;script&gt; &lt;&gt;</p>", Some("題<>名")).get
    assert(!post.subject.contains("<") && !post.message.contains("<script"), post.toString)
  }

  test("題名と同じ見出しが本文の先頭にあれば除く") {
    assertEquals(convert("<p>スレタイ: 題名<br>本文</p>", Some("題名")).map(post => (post.subject, post.message)), Some(("題名", "本文")))
    assertEquals(convert("<p>スレタイ: 別</p><p>本文</p>", Some("題名")).map(_.message), Some("スレタイ: 別<br><br>本文"))
  }

  test("返信は先頭のメンションを除き、返信先のアンカーを足す") {
    val reply = thread.copy(parent = Some(3))
    assertEquals(convert("<p>@x@y.example なるほど</p>", layout = reply).map(_.message), Some("&gt;&gt;3<br>なるほど"))
    assertEquals(convert("<p>&gt;&gt;3 なるほど</p>", layout = reply).map(_.message), Some("&gt;&gt;3 なるほど"))
    assertEquals(convert("<p>なるほど</p>", layout = thread.copy(parent = Some(1))).map(_.message), Some("なるほど"))
  }

  test("★と◆は置き換え、★表示の対象だけに★を付ける") {
    val fake = remoteActor("bob", display = Some("管理人 ★◆abc"))
    def name(starred: Boolean) =
      ImportedPost.convert(note(fake, "https://remote.example/1", "x"), fake, thread.copy(starred = starred)).map(_.name)
    assertEquals(name(false), Some("管理人 ☆◇abc"))
    assertEquals(name(true), Some("管理人 ☆◇abc ★"))
  }

  private val anonymous = remoteActor("774_news")
  private def convertAnonymous(content: String, layout: ImportedPost.Layout = thread) = {
    val post = ImportedPost.convert(note(anonymous, "https://remote.example/1", content), anonymous, layout).get
    (post.message, post.id, post.nameSuffix)
  }

  test("外部の匿名Actorの投稿は末尾の表示から、ID、識別子、スレ主の印を復元する") {
    val content = "<p>本文<br>[ID:AbC/+123 (ﾜｯﾁｮｲW) (主)]</p>"
    val id = "ID:AbC/+123@remote.example"
    assertEquals(convertAnonymous(content), ("本文", id, " </b>(ﾜｯﾁｮｲW)<b> </b>(主)<b>"))
    assertEquals(convertAnonymous(content, thread.copy(isOwnerHost = false)), ("本文", id, " </b>(ﾜｯﾁｮｲW)<b>"))
    assertEquals(convertAnonymous("<p>本文<br>[ID:AbC/+123]</p>"), ("本文", id, ""))
    assertEquals(convertAnonymous("<p>本文 [注]</p>"), ("本文 [注]", "ID:@774_news@remote.example", ""))
  }

  test("外部の識別子は、キャップや規制で使う識別子と区別する") {
    assertEquals(convertAnonymous("<p>本文<br>[ID:a (★)]</p>")._3, " </b>(☆)<b>")
    assertEquals(convertAnonymous("<p>本文<br>[ID:a (ﾜｯﾁｮｲ ab-0123456789abcdef)]</p>")._3, "")
  }

  test("公開Actorの投稿の末尾は本文のまま残す") {
    val post = convert("<p>本文<br>[ID:abc (★)]</p>").get
    assertEquals((post.id, post.nameSuffix), ("ID:@alice@remote.example", ""))
    assert(post.message.contains("[ID:abc"), post.message)
  }

  test("本文の無い投稿は変換しない") {
    assertEquals(convert("<p> </p>", Some("題名")), None)
  }
}
