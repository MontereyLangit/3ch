package io._3ch.bbs.model.federation

import io._3ch.bbs.model.entity.{Actor, ActorKey, ActorType, Board}

/**
  * 外部サーバに公開するActorの情報
  *
  * 内部アカウントIDは含めない
  *
  * @param id Actor URI
  * @param isGroup 板のGroup Actorか
  * @param username ユーザー名
  * @param name 表示名
  * @param summary 自己紹介のHTML（板のActorでなければNone）
  * @param icon アイコンのURL
  * @param url 表示用のURL
  * @param inbox inboxのURL
  * @param outbox outboxのURL
  * @param followers followersのURL
  * @param following followingのURL
  * @param sharedInbox sharedInboxのURL
  * @param keyId 鍵URI
  * @param publicKey 公開鍵（PEM）
  * @param createdAt 作成時刻（Unixミリ秒）
  */
final case class ActorProfile(
    id: String,
    isGroup: Boolean,
    username: String,
    name: String,
    summary: Option[String],
    icon: Option[String],
    url: String,
    inbox: String,
    outbox: String,
    followers: String,
    following: String,
    sharedInbox: String,
    keyId: String,
    publicKey: String,
    createdAt: Long
)

object ActorProfile {

  /** 名無しのアイコンのパス（全板共通） */
  private val AnonymousIcon = "/774.png"

  /** 看板画像の無い板のアイコンのパス */
  private val DefaultBoardIcon = "/static/board_icon.png"

  /**
    * このサイトのActorから公開する情報を作ります
    *
    * @param actor このサイトのActor
    * @param key 有効な署名鍵
    * @param board 板（板のActorでなければNone）
    * @param accountIcon アカウントのアイコンのパス（公開Actorでなければ None）
    * @param site このサイト
    * @return 公開する情報
    */
  def of(actor: Actor, key: ActorKey, board: Option[Board], accountIcon: Option[String], site: FederationSite): ActorProfile = {
    val stored = actor.name.orElse(actor.preferredUsername).getOrElse("")
    val isGroup = actor.`type` == ActorType.BoardGroup
    val icon = actor.`type` match {
      case ActorType.BoardGroup     => Some(board.flatMap(_.titlePicture).getOrElse(DefaultBoardIcon))
      case ActorType.BoardAnonymous => Some(AnonymousIcon)
      case _                        => accountIcon
    }
    ActorProfile(
      id = actor.id,
      isGroup = isGroup,
      username = actor.preferredUsername.getOrElse(""),
      name = if (isGroup) board.fold(stored)(_.title) else stored,
      summary = board.map(found => BoardActorSummary.create(found, actor.`type`, site)),
      icon = icon.map(path => if (path.startsWith("/")) site.origin + path else path),
      url = actor.boardId.fold(actor.id)(id => s"${site.origin}/${id.value}/"),
      inbox = actor.inbox,
      outbox = actor.outbox.getOrElse(""),
      followers = actor.followers.getOrElse(""),
      following = actor.following.getOrElse(""),
      sharedInbox = site.sharedInbox,
      keyId = key.id,
      publicKey = key.publicKey,
      createdAt = actor.createdAt
    )
  }
}
