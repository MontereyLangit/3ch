package io._3ch.bbs.util

import io._3ch.bbs.external.web.JsonObject
import io._3ch.bbs.model.federation.*

class ActivityJsonSuite extends munit.FunSuite {
  private val actor = "https://remote.example/users/a"
  private def decode(text: String) = JsonObject.parse(text).flatMap(ActivityDecoder.decodeActivity)

  test("フォローと、その取り消し・回答を読む") {
    val follow = s"""{"id":"https://remote.example/f","type":"Follow","actor":"$actor","object":"https://3ch.example/g"}"""
    assertEquals(decode(follow), Some(InboundActivity.Follow(actor, "https://remote.example/f", "https://3ch.example/g")))
    assertEquals(
      decode(s"""{"type":"Undo","actor":"$actor","object":$follow}"""),
      Some(InboundActivity.Unfollow(actor, "https://3ch.example/g"))
    )
    assertEquals(
      decode(s"""{"type":"Accept","actor":"$actor","object":$follow}"""),
      Some(InboundActivity.Answer(actor, "https://remote.example/f", true))
    )
  }

  test("他のActorの操作の取り消しは扱わない") {
    val follow = """{"type":"Follow","actor":"https://remote.example/users/b","object":"https://3ch.example/g"}"""
    assertEquals(decode(s"""{"type":"Undo","actor":"$actor","object":$follow}"""), Some(InboundActivity.Unsupported(actor)))
  }

  test("投稿の宛先・添付・メンションを読み、宛先は文字列と配列のどちらでもよい") {
    val note =
      s"""{"id":"https://remote.example/1","type":"Note","attributedTo":"$actor","content":"<p>x</p>","name":"無視","to":"as:Public",
"cc":["https://remote.example/f"],"attachment":[{"type":"Link","href":"https://l.example/"},{"type":"Image","url":"javascript:x"}],
"tag":{"type":"Mention","href":"https://3ch.example/g"}}"""
    val created = decode(s"""{"type":"Create","actor":"$actor","object":$note}""")
    val expected = RemoteObject(
      "https://remote.example/1",
      actor,
      None,
      "<p>x</p>",
      Vector("https://l.example/"),
      None,
      Vector("as:Public", "https://remote.example/f", "https://3ch.example/g")
    )
    assertEquals(created, Some(InboundActivity.Create(actor, ObjectReference("https://remote.example/1", Some(expected)))))
    assert(expected.isPublic)
  }

  test("共有は、中継されたActivityとObject IDを区別する") {
    assertEquals(
      decode(s"""{"type":"Announce","actor":"$actor","object":"https://remote.example/1"}"""),
      Some(InboundActivity.Announce(actor, Left("https://remote.example/1")))
    )
    assertEquals(
      decode(s"""{"type":"Announce","actor":"$actor","object":{"type":"Delete","actor":"$actor","object":"https://remote.example/1"}}"""),
      Some(InboundActivity.Announce(actor, Right(InboundActivity.Delete(actor, "https://remote.example/1"))))
    )
  }

  test("鍵の持ち主が違うActorは読まない") {
    def json(owner: String) =
      s"""{"id":"$actor","inbox":"$actor/inbox","publicKey":{"id":"$actor#k","owner":"$owner","publicKeyPem":"p"}}"""
    assertEquals(JsonObject.parse(json(actor)).flatMap(ActivityDecoder.decodeActor).map(_.keyId), Some(s"$actor#k"))
    assertEquals(JsonObject.parse(json("https://evil.example/")).flatMap(ActivityDecoder.decodeActor), None)
  }

  test("スレッドは、中継では題名付きのPage、それ以外では本文に題名を書いたNoteにする") {
    val thread = FederatedArticle("https://3ch.example/1", "u", actor, "f", "g", Some("題<&"), "<p>x</p>", "x", None, None, 0)
    val note = JsonObject.parse(ActivityEncoder.encodeArticle(thread, isPage = false)).get
    assertEquals((note.text("type"), note.text("name"), note.text("audience")), (Some("Note"), None, Some("g")))
    assertEquals(note.text("content"), Some("<p>スレタイ: 題&lt;&amp;<br>x</p>"))
    assertEquals(note.text("_misskey_content"), Some("スレタイ: 題<&\nx"))
    assertEquals(ActivityDecoder.decodeObject(note).flatMap(_.title), Some("題<&"))
    val relayed = ActivityEncoder.encodeActivity(OutboundActivity.Relay("r", "g/", OutboundActivity.Create("c", thread)))
    val page = JsonObject.parse(relayed).flatMap(_.child("object")).flatMap(_.child("object")).get
    assertEquals((page.text("type"), page.text("name"), page.text("content")), (Some("Page"), Some("題<&"), Some("<p>x</p>")))
  }

  test("返信はNoteにし、トップレベルだけに@contextを付ける") {
    val reply = FederatedArticle(
      "https://3ch.example/1",
      "u",
      actor,
      "f",
      "g",
      None,
      "<p>x</p>",
      "x",
      Some("p"),
      Some(ActorMention("m", "@m@remote.example")),
      0
    )
    val created = ActivityEncoder.encodeActivity(OutboundActivity.Relay("r", "g/", OutboundActivity.Create("c", reply)))
    val note = JsonObject.parse(created).flatMap(_.child("object")).flatMap(_.child("object")).get
    assertEquals((note.text("type"), note.text("inReplyTo"), note.text("name")), (Some("Note"), Some("p"), None))
    assert(note.texts("cc").contains("m"))
    assertEquals(created.split("@context").length, 2)
  }
}
