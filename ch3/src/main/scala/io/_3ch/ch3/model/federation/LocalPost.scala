package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.{ActorType, Post}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

/**
  * 配送の対象になった、このサイトの投稿
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param post 保存したレス
  * @param authorType 配送に使うActorの種類
  * @param accountId 投稿者の内部アカウントID（公開Actorの特定だけに使い、配送しない）
  */
final case class LocalPost(boardId: BoardId, threadKey: ThreadKey, post: Post, authorType: ActorType, accountId: String)
