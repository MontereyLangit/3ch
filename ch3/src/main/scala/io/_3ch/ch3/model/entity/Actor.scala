package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.BoardId

/**
  * ActivityPubのActorの種類
  *
  * @param code 保存する値
  */
enum ActorType(val code: String) {

  /** アカウントの公開Actor */
  case Public extends ActorType("public")

  /** 板のGroup Actor */
  case BoardGroup extends ActorType("board_group")

  /** 板の匿名Actor */
  case BoardAnonymous extends ActorType("board_anonymous")

  /** 外部サーバのActor */
  case External extends ActorType("external")
}

/**
  * ActivityPubのActor
  *
  * @param id Actor URI
  * @param type 種類
  * @param accountsId 内部アカウントID（公開Actorのみ）
  * @param boardId 板ID（板のActorのみ）
  * @param preferredUsername ユーザー名
  * @param name 表示名
  * @param inbox inboxのURL
  * @param sharedInbox sharedInboxのURL
  * @param outbox outboxのURL
  * @param followers followersのURL
  * @param following followingのURL
  * @param documentJson 取得したActorのJSON（外部Actorのみ）
  * @param fetchedAt 取得時刻（Unixミリ秒、外部Actorのみ）
  * @param createdAt 作成時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class Actor(
    id: String,
    `type`: ActorType,
    accountsId: Option[String],
    boardId: Option[BoardId],
    preferredUsername: Option[String],
    name: Option[String],
    inbox: String,
    sharedInbox: Option[String],
    outbox: Option[String],
    followers: Option[String],
    following: Option[String],
    documentJson: Option[String],
    fetchedAt: Option[Long],
    createdAt: Long,
    updatedAt: Long
)

/**
  * Actorの署名鍵
  *
  * @param id 鍵URI
  * @param actorsId Actor URI
  * @param publicKey 公開鍵（PEM）
  * @param privateKeyEncrypted 暗号化した秘密鍵（ローカルActorのみ）
  * @param createdAt 作成時刻（Unixミリ秒）
  * @param revokedAt 失効時刻（Unixミリ秒）
  */
final case class ActorKey(
    id: String,
    actorsId: String,
    publicKey: String,
    privateKeyEncrypted: Option[Vector[Byte]],
    createdAt: Long,
    revokedAt: Option[Long]
)

/**
  * フォローの状態
  *
  * @param code 保存する値
  */
enum FollowStatus(val code: String) {

  /** 承認待ち */
  case Pending extends FollowStatus("pending")

  /** 承認済み */
  case Accepted extends FollowStatus("accepted")

  /** 拒否済み */
  case Rejected extends FollowStatus("rejected")
}

/**
  * Actor間のフォロー
  *
  * @param followerId フォローする側のActor URI
  * @param followingId フォローされる側のActor URI
  * @param activityId FollowのActivity ID
  * @param status 状態
  * @param createdAt 作成時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class ActorFollow(
    followerId: String,
    followingId: String,
    activityId: Option[String],
    status: FollowStatus,
    createdAt: Long,
    updatedAt: Long
)

/**
  * ★を表示する外部Actor
  *
  * @param actorsId Actor URI
  * @param name 表示名
  * @param createdAt 登録時刻（Unixミリ秒）
  */
final case class ExternalActorCap(actorsId: String, name: Option[String], createdAt: Long)
