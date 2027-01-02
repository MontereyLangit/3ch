package io._3ch.ch3.model.federation

import io._3ch.ch3.common.model.BoardId

/**
  * このサイトのActorのユーザー名（docs/bd/PHOEBE.md）
  */
object LocalActorName {

  /** 板のGroup Actorのユーザー名の始まり */
  val GroupPrefix = "bbs_"

  /** 板の匿名Actorのユーザー名の始まり */
  val AnonymousPrefix = "774_"

  /**
    * 板のGroup Actorのユーザー名を返します
    *
    * @param board 板ID
    * @return ユーザー名
    */
  def group(board: BoardId): String = GroupPrefix + board.value

  /**
    * 板の匿名Actorのユーザー名を返します
    *
    * @param board 板ID
    * @return ユーザー名
    */
  def anonymous(board: BoardId): String = AnonymousPrefix + board.value

  /**
    * 板のActorと紛らわしいユーザー名かを判定します
    *
    * @param username 小文字のユーザー名
    * @return 板のActorのための名前か
    */
  def isBoard(username: String): Boolean = username.startsWith(GroupPrefix) || username.startsWith(AnonymousPrefix)
}
