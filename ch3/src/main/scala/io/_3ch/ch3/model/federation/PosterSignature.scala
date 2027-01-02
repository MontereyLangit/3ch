package io._3ch.ch3.model.federation

/**
  * 匿名の投稿の末尾に付いた、投稿者の表示
  *
  * @param id ID:を除いたID
  * @param slip 名前欄の識別子
  * @param isOwner スレ主の印があるか
  */
final case class PosterSignature(id: Option[String], slip: Option[String], isOwner: Boolean)
