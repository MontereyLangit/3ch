package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}

/**
  * スレッドフィードに載せるレス
  *
  * スレッドごとに>>1と最新のレスだけを持つ
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param resNo レス番号
  * @param name 名前欄
  * @param mail メール欄
  * @param date 日付欄の表示文字列
  * @param id ID欄の表示文字列
  * @param message 本文
  * @param subject スレッドタイトル（>>1のみ）
  * @param pv 最後の書き込み時点のPV数（>>1のみ）
  * @param ccu 最後の書き込み時点の同時接続数（>>1のみ）
  * @param createdAt 書き込み時刻（Unixミリ秒）
  */
final case class FeedPost(
    boardId: BoardId,
    threadKey: ThreadKey,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[ThreadTitle],
    pv: Option[Int],
    ccu: Option[Int],
    createdAt: Long
)

/**
  * 新着レス
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param threadSubject スレッドタイトル
  * @param resNo レス番号
  * @param name 名前欄
  * @param mail メール欄
  * @param date 日付欄の表示文字列
  * @param id ID欄の表示文字列
  * @param message 本文
  * @param createdAt 書き込み時刻（Unixミリ秒）
  */
final case class NewPost(
    boardId: BoardId,
    threadKey: ThreadKey,
    threadSubject: ThreadTitle,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    createdAt: Long
)
