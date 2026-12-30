package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BbsSettings, BoardId}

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
)

/**
  * BBSMENUの1行
  *
  * @param categoryId カテゴリID
  * @param categoryName カテゴリ名
  * @param boardId 板ID
  * @param title 板名
  */
final case class BoardMenuEntry(categoryId: Int, categoryName: String, boardId: BoardId, title: String)
