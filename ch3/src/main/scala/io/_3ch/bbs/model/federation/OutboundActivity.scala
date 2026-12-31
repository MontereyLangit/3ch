package io._3ch.bbs.model.federation

/**
  * 配送する投稿でのメンション
  *
  * @param actor メンション先のActor URI
  * @param handle @から始まるアカウント名
  */
final case class ActorMention(actor: String, handle: String)

/**
  * 外部サーバに配送する投稿
  *
  * 内部アカウントID、IPアドレス、端末情報などは持たない
  *
  * @param id Object ID
  * @param url 表示用のURL
  * @param author 投稿者のActor URI
  * @param followers 投稿者のfollowersのURL
  * @param community スレッドが属するGroupのActor URI
  * @param title スレッドタイトル（返信ならNone）
  * @param html 本文のHTML
  * @param text 本文の文字列
  * @param inReplyTo 返信先のObject ID
  * @param mention 返信先の投稿者へのメンション
  * @param publishedAt 投稿時刻（Unixミリ秒）
  */
final case class FederatedArticle(
    id: String,
    url: String,
    author: String,
    followers: String,
    community: String,
    title: Option[String],
    html: String,
    text: String,
    inReplyTo: Option[String],
    mention: Option[ActorMention],
    publishedAt: Long
)

/**
  * 外部サーバに配送するActivity
  */
enum OutboundActivity {

  /** Activity ID */
  def id: String

  /** 操作するActorのURI（署名に使う鍵の持ち主） */
  def signer: String = this match {
    case Create(_, article)         => article.author
    case Update(_, article, _)      => article.author
    case Follow(_, actor, _)        => actor
    case Unfollow(_, actor, _, _)   => actor
    case Accept(_, actor, _, _)     => actor
    case Delete(_, actor, _, _)     => actor
    case Share(_, actor, _)         => actor
    case Relay(_, actor, _)         => actor
    case RelayReceived(_, actor, _) => actor
  }

  /**
    * フォローの申請
    *
    * @param id Activity ID
    * @param actor フォローする側のActor URI
    * @param target フォローされる側のActor URI
    */
  case Follow(id: String, actor: String, target: String)

  /**
    * フォローの解除
    *
    * @param id Activity ID
    * @param actor フォローする側のActor URI
    * @param target フォローされる側のActor URI
    * @param follow 解除するFollowのActivity ID
    */
  case Unfollow(id: String, actor: String, target: String, follow: String)

  /**
    * フォローの承認
    *
    * @param id Activity ID
    * @param actor フォローされる側のActor URI
    * @param follow 承認するFollowのActivity ID
    * @param follower フォローする側のActor URI
    */
  case Accept(id: String, actor: String, follow: String, follower: String)

  /**
    * 投稿
    *
    * @param id Activity ID
    * @param article 投稿
    */
  case Create(id: String, article: FederatedArticle)

  /**
    * 投稿の編集
    *
    * @param id Activity ID
    * @param article 編集後の投稿
    * @param updatedAt 編集時刻（Unixミリ秒）
    */
  case Update(id: String, article: FederatedArticle, updatedAt: Long)

  /**
    * 投稿の削除
    *
    * @param id Activity ID
    * @param actor 投稿者のActor URI
    * @param target 削除したObject ID
    * @param community スレッドが属するGroupのActor URI
    */
  case Delete(id: String, actor: String, target: String, community: String)

  /**
    * 投稿の共有
    *
    * @param id Activity ID
    * @param actor GroupのActor URI
    * @param target 共有するObject ID
    */
  case Share(id: String, actor: String, target: String)

  /**
    * Groupの参加者へのActivityの中継（FEP-1b12）
    *
    * @param id Activity ID
    * @param actor GroupのActor URI
    * @param activity 中継するActivity
    */
  case Relay(id: String, actor: String, activity: OutboundActivity)

  /**
    * 外部サーバから届いたActivityの中継（FEP-1b12）
    *
    * @param id Activity ID
    * @param actor GroupのActor URI
    * @param json 届いたActivityのJSON
    */
  case RelayReceived(id: String, actor: String, json: String)
}
