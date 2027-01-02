package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.{Actor, ActorKey, ActorType}

/**
  * 取得した外部Actor
  *
  * @param id Actor URI
  * @param username ユーザー名
  * @param name 表示名
  * @param inbox inboxのURL
  * @param sharedInbox sharedInboxのURL
  * @param outbox outboxのURL
  * @param followers followersのURL
  * @param following followingのURL
  * @param keyId 鍵URI
  * @param publicKey 公開鍵（PEM）
  * @param document 取得したJSON
  */
final case class RemoteActor(
    id: String,
    username: Option[String],
    name: Option[String],
    inbox: String,
    sharedInbox: Option[String],
    outbox: Option[String],
    followers: Option[String],
    following: Option[String],
    keyId: String,
    publicKey: String,
    document: String
) {

  /**
    * 保存するActorにします
    *
    * @param now 取得時刻（Unixミリ秒）
    * @return Actor
    */
  def toActor(now: Long): Actor = Actor(
    id = id,
    `type` = ActorType.External,
    accountsId = None,
    boardId = None,
    preferredUsername = username,
    name = name,
    inbox = inbox,
    sharedInbox = sharedInbox,
    outbox = outbox,
    followers = followers,
    following = following,
    documentJson = Some(document),
    fetchedAt = Some(now),
    createdAt = now,
    updatedAt = now
  )

  /**
    * 保存する署名鍵にします
    *
    * @param now 取得時刻（Unixミリ秒）
    * @return 署名鍵
    */
  def toKey(now: Long): ActorKey = ActorKey(keyId, id, publicKey, None, now, None)
}

/**
  * 外部サーバの投稿
  *
  * @param id Object ID
  * @param author 投稿者のActor URI
  * @param title 題名（スレッド以外の投稿ならNone）
  * @param content 本文のHTML
  * @param links 添付ファイルとリンク先のURL
  * @param inReplyTo 返信先のObject ID
  * @param recipients 宛先のURI
  */
final case class RemoteObject(
    id: String,
    author: String,
    title: Option[String],
    content: String,
    links: Vector[String],
    inReplyTo: Option[String],
    recipients: Vector[String]
) {

  /**
    * 全体に公開された投稿かを判定します
    *
    * @return 公開された投稿か
    */
  def isPublic: Boolean = recipients.exists(RemoteObject.PublicAddresses.contains)
}

object RemoteObject {

  /** 全体公開を表す宛先 */
  val Public = "https://www.w3.org/ns/activitystreams#Public"

  /** 全体公開を表す宛先の、短縮形を含む書き方 */
  private val PublicAddresses = Set(Public, "as:Public", "Public")
}

/**
  * Activityに含まれる投稿
  *
  * @param id Object ID
  * @param embedded 埋め込まれた投稿の内容（IDだけならNone）
  */
final case class ObjectReference(id: String, embedded: Option[RemoteObject])
