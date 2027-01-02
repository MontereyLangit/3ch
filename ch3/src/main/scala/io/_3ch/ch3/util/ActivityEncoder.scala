package io._3ch.ch3.util

import io._3ch.ch3.model.federation.{ActorProfile, FederatedArticle, FederatedText, OutboundActivity, RemoteObject}
import io._3ch.ch3.model.posting.FormSanitizer

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 外部サーバに送るActivityPubのJSONの組み立て
  *
  * トップレベルのJSONだけに @context を付ける
  */
object ActivityEncoder {

  private val ActivityStreams = "https://www.w3.org/ns/activitystreams"

  /** 投稿とActorに使う語彙 */
  private def context: js.Array[js.Any] = js.Array(
    ActivityStreams,
    "https://w3id.org/security/v1",
    js.Dynamic.literal(
      "manuallyApprovesFollowers" -> "as:manuallyApprovesFollowers",
      "discoverable" -> "http://joinmastodon.org/ns#discoverable",
      "misskey" -> "https://misskey-hub.net/ns#",
      "_misskey_content" -> "misskey:_misskey_content",
      "lemmy" -> "https://join-lemmy.org/ns#",
      "postingRestrictedToMods" -> "lemmy:postingRestrictedToMods",
      "stickied" -> "lemmy:stickied"
    )
  )

  /**
    * ActivityをJSONにします
    *
    * @param activity Activity
    * @return JSON
    */
  def encodeActivity(activity: OutboundActivity): String = stringify(activityOf(activity))

  /**
    * 投稿をJSONにします
    *
    * @param article 投稿
    * @param isPage スレッドを題名付きのPageにするか
    * @return JSON
    */
  def encodeArticle(article: FederatedArticle, isPage: Boolean): String = stringify(articleOf(article, None, isPage))

  /**
    * 削除済みの投稿をJSONにします
    *
    * @param id Object ID
    * @return JSON
    */
  def encodeTombstone(id: String): String = stringify(tombstone(id))

  /**
    * ActorをJSONにします
    *
    * @param profile Actorの公開情報
    * @return JSON
    */
  def encodeActor(profile: ActorProfile): String = {
    val json = js.Dynamic.literal(
      id = profile.id,
      `type` = if (profile.isGroup) "Group" else "Person",
      preferredUsername = profile.username,
      name = profile.name,
      url = profile.url,
      inbox = profile.inbox,
      outbox = profile.outbox,
      followers = profile.followers,
      following = profile.following,
      endpoints = js.Dynamic.literal(sharedInbox = profile.sharedInbox),
      publicKey = js.Dynamic.literal(id = profile.keyId, owner = profile.id, publicKeyPem = profile.publicKey),
      manuallyApprovesFollowers = false,
      discoverable = true,
      published = timestamp(profile.createdAt)
    )
    if (profile.isGroup) json.postingRestrictedToMods = false
    profile.summary.foreach(json.summary = _)
    profile.icon.foreach(url => json.icon = js.Dynamic.literal(`type` = "Image", url = url))
    stringify(json)
  }

  /**
    * outboxをJSONにします
    *
    * 板のGroup ActorのoutboxはAnnounceで中継した形、それ以外はCreateを載せる
    *
    * @param id outboxのURL
    * @param community Group ActorのURI（それ以外のActorならNone）
    * @param total 投稿の総数
    * @param articles 最近の投稿
    * @return JSON
    */
  def encodeOutbox(id: String, community: Option[String], total: Int, articles: Vector[FederatedArticle]): String = {
    val items = articles.map { article =>
      val create = OutboundActivity.Create(s"${article.id}#create", article)
      activityOf(community.fold[OutboundActivity](create)(OutboundActivity.Relay(s"${article.id}#relay", _, create)))
    }
    stringify(js.Dynamic.literal(id = id, `type` = "OrderedCollection", totalItems = total, orderedItems = items.toJSArray))
  }

  /**
    * 件数だけを公開するコレクションをJSONにします
    *
    * @param id コレクションのURL
    * @param total 件数
    * @return JSON
    */
  def encodeCollection(id: String, total: Int): String =
    stringify(js.Dynamic.literal(id = id, `type` = "Collection", totalItems = total, items = js.Array[js.Any]()))

  private def stringify(json: js.Dynamic): String = {
    val complete = js.Dynamic.literal("@context" -> context)
    js.JSON.stringify(js.Object.assign(complete.asInstanceOf[js.Object], json.asInstanceOf[js.Object]))
  }

  /** 中継するActivityなら、投稿をLemmyなどの掲示板に向けた形にする */
  private def activityOf(activity: OutboundActivity, isPage: Boolean = false): js.Dynamic = activity match {
    case OutboundActivity.Follow(id, actor, target)           => simple(id, "Follow", actor, target, Vector(target))
    case OutboundActivity.Unfollow(id, actor, target, follow) =>
      simple(id, "Undo", actor, simple(follow, "Follow", actor, target, Vector(target)), Vector(target))
    case OutboundActivity.Accept(id, actor, follow, follower) =>
      simple(id, "Accept", actor, simple(follow, "Follow", follower, actor, Vector(actor)), Vector(follower))
    case OutboundActivity.Create(id, article) =>
      posted(id, "Create", article, articleOf(article, None, isPage), article.publishedAt)
    case OutboundActivity.Update(id, article, updatedAt) =>
      posted(id, "Update", article, articleOf(article, Some(updatedAt), isPage), updatedAt)
    case OutboundActivity.Delete(id, actor, target, community) =>
      val json = simple(id, "Delete", actor, tombstone(target), Vector(RemoteObject.Public))
      json.cc = js.Array(community)
      json.audience = community
      json
    case OutboundActivity.Share(id, actor, target)          => shared(id, actor, target)
    case OutboundActivity.Relay(id, actor, relayed)         => shared(id, actor, activityOf(relayed, isPage = true))
    case OutboundActivity.RelayReceived(id, actor, relayed) => shared(id, actor, js.JSON.parse(relayed))
  }

  private def simple(id: String, kind: String, actor: String, target: js.Any, to: Vector[String]): js.Dynamic =
    js.Dynamic.literal(id = id, `type` = kind, actor = actor, `object` = target, to = to.toJSArray)

  /** 中継と共有。宛先はGroupのフォロワー */
  private def shared(id: String, actor: String, target: js.Any): js.Dynamic = {
    val json = simple(id, "Announce", actor, target, Vector(RemoteObject.Public))
    json.cc = js.Array(s"${actor}followers/")
    json
  }

  private def posted(id: String, kind: String, article: FederatedArticle, content: js.Dynamic, at: Long): js.Dynamic = {
    val json = simple(id, kind, article.author, content, Vector(RemoteObject.Public))
    json.cc = content.cc
    json.audience = article.community
    json.published = timestamp(at)
    json
  }

  /**
    * 投稿のJSONを組み立てます
    *
    * 中継するスレッドはLemmyの投稿と同じ題名付きのPageにする
    * MisskeyとMastodonはnameがあると本文の表示を変えるので、それ以外はNoteにして本文に題名を書き、nameMapで題名を伝える
    */
  private def articleOf(article: FederatedArticle, updatedAt: Option[Long], isPage: Boolean): js.Dynamic = {
    val heading = article.title.filterNot(_ => isPage).map(FederatedText.ThreadLabel + _)
    val json = js.Dynamic.literal(
      id = article.id,
      `type` = if (article.title.isDefined && isPage) "Page" else "Note",
      attributedTo = article.author,
      url = article.url,
      to = js.Array(RemoteObject.Public),
      cc = (Vector(article.community, article.followers) ++ article.mention.map(_.actor)).toJSArray,
      audience = article.community,
      content = heading.fold(article.html)(text => s"<p>${FormSanitizer.sanitize(text)}<br>${article.html.stripPrefix("<p>")}"),
      mediaType = "text/html",
      published = timestamp(article.publishedAt),
      sensitive = false,
      tag = article.mention.toList.map(mention =>
        js.Dynamic.literal(`type` = "Mention", href = mention.actor, name = mention.handle)
      ).toJSArray
    )
    article.title.foreach { title =>
      if (isPage) {
        json.name = title
        json.stickied = false
      } else json.nameMap = js.Dynamic.literal("ja" -> title)
    }
    json._misskey_content = heading.fold("")(_ + "\n") + article.text
    article.inReplyTo.foreach(parent => json.inReplyTo = parent)
    updatedAt.foreach(at => json.updated = timestamp(at))
    json
  }

  private def tombstone(id: String): js.Dynamic = js.Dynamic.literal(id = id, `type` = "Tombstone")

  private def timestamp(millis: Long): String = new js.Date(millis.toDouble).toISOString()
}
