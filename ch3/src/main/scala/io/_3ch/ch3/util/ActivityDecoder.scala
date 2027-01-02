package io._3ch.ch3.util

import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.model.federation.{InboundActivity, ObjectReference, RemoteActor, RemoteObject}

/**
  * 外部サーバから受け取ったActivityPubのJSONの読み取り
  *
  * 必要な項目が無いか型が合わなければNone
  */
object ActivityDecoder {

  /** 投稿として扱う種類のうち、題名を持つもの */
  private val Titled = Set("Page", "Article")

  /** 投稿として扱う種類 */
  private val Posts = Titled + "Note"

  /**
    * Activityを読みます
    *
    * @param json JSON
    * @return Activity
    */
  def decodeActivity(json: JsonObject): Option[InboundActivity] = json.reference("actor").flatMap { actor =>
    json.text("type").flatMap {
      case "Follow" => for {
          id <- json.text("id")
          target <- json.reference("object")
        } yield InboundActivity.Follow(actor, id, target)
      case "Accept"   => json.reference("object").map(InboundActivity.Answer(actor, _, accepted = true))
      case "Reject"   => json.reference("object").map(InboundActivity.Answer(actor, _, accepted = false))
      case "Create"   => decodeReference(json).map(InboundActivity.Create(actor, _))
      case "Update"   => decodeReference(json).map(InboundActivity.Update(actor, _))
      case "Delete"   => json.reference("object").map(InboundActivity.Delete(actor, _))
      case "Announce" =>
        json.child("object").flatMap(decodeActivity).map(Right(_)).orElse(json.reference("object").map(Left(_)))
          .map(InboundActivity.Announce(actor, _))
      case "Block" => json.reference("object").map(InboundActivity.Block(actor, _))
      case "Undo"  => Some(json.child("object").flatMap(decodeUndone(actor, _)).getOrElse(InboundActivity.Unsupported(actor)))
      case _       => Some(InboundActivity.Unsupported(actor))
    }
  }

  /**
    * 投稿を読みます
    *
    * @param json JSON
    * @return 投稿（投稿として扱わない種類ならNone）
    */
  def decodeObject(json: JsonObject): Option[RemoteObject] = for {
    kind <- json.text("type").filter(Posts.contains)
    id <- json.text("id")
    author <- json.reference("attributedTo").orElse(json.children("attributedTo").flatMap(_.text("id")).headOption)
      .orElse(json.texts("attributedTo").headOption)
  } yield RemoteObject(
    id = id,
    author = author,
    title =
      json.text("name").filter(_ => Titled.contains(kind)).orElse(json.child("nameMap").flatMap(_.text("ja"))).filter(_.trim.nonEmpty),
    content = Seq(json.text("summary").filter(_.nonEmpty).map(text => s"<p>$text</p>"), json.text("content")).flatten.mkString,
    links = nested(json, "attachment").flatMap(attached => attached.text("href").orElse(attached.text("url")))
      .filter(_.matches("https?://\\S+")).distinct,
    inReplyTo = json.reference("inReplyTo"),
    recipients = Vector("to", "cc", "audience").flatMap(json.texts) ++ nested(json, "tag").filter(_.text("type").contains("Mention"))
      .flatMap(_.text("href"))
  )

  /**
    * Actorを読みます
    *
    * @param json JSON
    * @return Actor（公開鍵が無ければNone）
    */
  def decodeActor(json: JsonObject): Option[RemoteActor] = for {
    id <- json.text("id")
    inbox <- json.text("inbox")
    key <- json.child("publicKey")
    keyId <- key.text("id")
    publicKey <- key.text("publicKeyPem")
    if key.text("owner").contains(id)
  } yield RemoteActor(
    id = id,
    username = json.text("preferredUsername").filter(_.matches("[A-Za-z0-9_.-]{1,128}")),
    name = json.text("name"),
    inbox = inbox,
    sharedInbox = json.child("endpoints").flatMap(_.text("sharedInbox")),
    outbox = json.text("outbox"),
    followers = json.text("followers"),
    following = json.text("following"),
    keyId = keyId,
    publicKey = publicKey,
    document = json.stringify
  )

  private def decodeUndone(actor: String, undone: JsonObject): Option[InboundActivity] =
    undone.reference("object").filter(_ => undone.reference("actor").contains(actor)).flatMap { target =>
      undone.text("type").collect {
        case "Follow" => InboundActivity.Unfollow(actor, target)
        case "Block"  => InboundActivity.Unblock(actor, target)
      }
    }

  private def decodeReference(json: JsonObject): Option[ObjectReference] =
    json.reference("object").map(id => ObjectReference(id, json.child("object").flatMap(decodeObject)))

  private def nested(json: JsonObject, name: String): Vector[JsonObject] = json.child(name).toList.toVector ++ json.children(name)

  extension (json: JsonObject) {

    /** URIか、idを持つオブジェクトの項目からURIを読む */
    private def reference(name: String): Option[String] = json.text(name).orElse(json.child(name).flatMap(_.text("id")))
  }
}
