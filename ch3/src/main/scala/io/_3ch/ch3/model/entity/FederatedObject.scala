package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BoardId, ThreadKey}

/**
  * レスとActivityPubの投稿の対応
  *
  * @param id Object ID
  * @param actorsId 投稿者のActor URI
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param resNo レス番号（書き込む前に確保しただけならNone）
  * @param community スレッドが属する外部のGroup（このサイトの板のGroupならNone）
  * @param createdAt 登録時刻（Unixミリ秒）
  * @param deletedAt 削除時刻（Unixミリ秒）
  */
final case class FederatedObject(
    id: String,
    actorsId: String,
    boardId: BoardId,
    threadKey: ThreadKey,
    resNo: Option[Int],
    community: Option[String],
    createdAt: Long,
    deletedAt: Option[Long]
)
