package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.{Actor, ActorType}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

/** 連合のテストで使う値 */
object FederationTestKit {
  val T = 1797724800000L
  val site: FederationSite = FederationSite.parse("https://3ch.example").get
  val news: BoardId = BoardId.create("news").toOption.get
  val key: ThreadKey = ThreadKey.create(1797724800L).toOption.get

  def remoteActor(name: String, host: String = "remote.example", display: Option[String] = None): Actor = {
    val id = s"https://$host/users/$name"
    Actor(
      id,
      ActorType.External,
      None,
      None,
      Some(name),
      display,
      s"$id/inbox",
      Some(s"https://$host/inbox"),
      None,
      None,
      None,
      None,
      Some(T),
      T,
      T
    )
  }

  def localActor(username: String, kind: ActorType, board: Option[BoardId] = None, account: Option[String] = None): Actor = {
    val id = site.actor(username)
    Actor(
      id,
      kind,
      account,
      board,
      Some(username),
      None,
      s"${id}inbox/",
      Some(site.sharedInbox),
      Some(s"${id}outbox/"),
      Some(s"${id}followers/"),
      Some(s"${id}following/"),
      None,
      None,
      T,
      T
    )
  }

  val group: Actor = localActor("bbs_news", ActorType.BoardGroup, Some(news))

  def note(author: Actor, id: String, content: String, title: Option[String] = None, inReplyTo: Option[String] = None): RemoteObject =
    RemoteObject(id, author.id, title, content, Vector.empty, inReplyTo, Vector(RemoteObject.Public, group.id))
}
