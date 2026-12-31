package io._3ch.bbs.model.federation

/**
  * 外部サーバから届いたActivity
  */
enum InboundActivity {

  /** 操作したActorのURI */
  def actor: String

  /**
    * フォローの申請
    *
    * @param actor フォローする側のActor URI
    * @param id Activity ID
    * @param target フォローされる側のActor URI
    */
  case Follow(actor: String, id: String, target: String)

  /**
    * フォローの解除
    *
    * @param actor フォローする側のActor URI
    * @param target フォローされる側のActor URI
    */
  case Unfollow(actor: String, target: String)

  /**
    * フォローへの回答
    *
    * @param actor 回答したActor URI
    * @param follow FollowのActivity ID
    * @param accepted 承認したか
    */
  case Answer(actor: String, follow: String, accepted: Boolean)

  /**
    * 投稿
    *
    * @param actor 投稿者のActor URI
    * @param post 投稿
    */
  case Create(actor: String, post: ObjectReference)

  /**
    * 投稿の編集
    *
    * @param actor 編集したActor URI
    * @param post 編集後の投稿
    */
  case Update(actor: String, post: ObjectReference)

  /**
    * 投稿かActorの削除
    *
    * @param actor 削除したActor URI
    * @param target 削除されたURI
    */
  case Delete(actor: String, target: String)

  /**
    * 投稿か、他のActorのActivityの共有
    *
    * @param actor 共有したActor URI
    * @param shared 共有したObject IDか、Activity
    */
  case Announce(actor: String, shared: Either[String, InboundActivity])

  /**
    * ブロック
    *
    * @param actor ブロックする側のActor URI
    * @param target ブロックされる側のActor URI
    */
  case Block(actor: String, target: String)

  /**
    * ブロックの解除
    *
    * @param actor ブロックする側のActor URI
    * @param target ブロックされる側のActor URI
    */
  case Unblock(actor: String, target: String)

  /**
    * 扱わない種類のActivity
    *
    * @param actor 操作したActor URI
    */
  case Unsupported(actor: String)
}
