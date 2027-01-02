package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BbsSettings, BoardId}

/**
  * 板のカテゴリ
  *
  * @param id カテゴリID
  * @param name カテゴリ名
  * @param sortOrder BBSMENUでの並び順
  */
final case class Category(id: Int, name: String, sortOrder: Int)

/**
  * 板
  *
  * @param boardId 板ID
  * @param title 板名
  * @param settingTxt 板設定（SETTING.TXT）
  * @param headTxt head.txtの本文
  * @param categoriesId カテゴリID（NoneはBBSMENUに載せない）
  * @param sortOrder カテゴリ内の並び順
  * @param createdAt 作成時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class Board(
    boardId: BoardId,
    title: String,
    settingTxt: BbsSettings,
    headTxt: String,
    categoriesId: Option[Int],
    sortOrder: Int,
    createdAt: Long,
    updatedAt: Long
) {

  /**
    * 板の看板画像（BBS_TITLE_PICTURE）を返します
    *
    * @return httpsのURLか、/ で始まるこのサイトのパス（未指定か不正ならNone）
    */
  def titlePicture: Option[String] =
    settingTxt.get("BBS_TITLE_PICTURE").map(_.trim).filter(_.matches("(?:https://[^/\\s]+)?/(?!/)\\S*"))
}

object Board {

  /**
    * 板を作ります
    *
    * ※BBSMENUはBBS_D1.boardsを元に生成するため、ここで作っても板一覧には載らない
    *
    * @param id 板ID
    * @param settings 板設定
    * @param headTxt head.txtの本文
    * @param now 現在時刻（Unixミリ秒）
    * @return 板
    */
  def create(id: BoardId, settings: BbsSettings, headTxt: String, now: Long): Board =
    Board(id, titleOf(id, settings), settings, headTxt, None, 0, now, now)

  /**
    * 未登録の板を、既定の板設定で作ります
    *
    * 板名は既定の板設定のBBS_TITLE、head.txtは空
    * 未登録の板を表示するときと、スレ立てなどで板を登録するときに使う
    *
    * @param id 板ID
    * @param now 現在時刻（Unixミリ秒）
    * @return 板
    */
  def initial(id: BoardId, now: Long): Board = create(id, BbsSettings.create(BbsSettings.defaultText, id), "", now)

  /**
    * 板設定から板名を求めます
    *
    * @param id 板ID
    * @param settings 板設定
    * @return 板名（BBS_TITLEが無ければ板ID）
    */
  def titleOf(id: BoardId, settings: BbsSettings): String = settings.get("BBS_TITLE").getOrElse(id.value)
}

/**
  * BBSMENUの1行
  *
  * @param categoryId カテゴリID
  * @param categoryName カテゴリ名
  * @param boardId 板ID
  * @param title 板名
  */
final case class BoardMenuEntry(categoryId: Int, categoryName: String, boardId: BoardId, title: String)
