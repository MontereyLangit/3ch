package io._3ch.bbs.durable.schema

import io._3ch.bbs.external.sql.SqlRow

/**
  * スレッド一覧の1行
  *
  * 本文の正本はThread DOにあり、一覧・検索・スレ立て規制用の写しを表す
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param subject スレッドタイトル
  * @param createrId スレッドタイトルの後ろに付く作成者ID
  * @param resnum レス数
  * @param pv 最後の書き込み時点のPV数
  * @param ccu 最後の書き込み時点の同時接続数
  * @param status 状態
  * @param lastPostedAt 最終書き込み時刻（Unixミリ秒）
  */
final case class ThreadRow(
    boardId: String,
    threadKey: Long,
    subject: String,
    createrId: Option[String],
    resnum: Int,
    pv: Int,
    ccu: Int,
    status: String,
    lastPostedAt: Long
) derives SqlRow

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
final case class FeedPostRow(
    boardId: String,
    threadKey: Long,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[String],
    pv: Option[Int],
    ccu: Option[Int],
    createdAt: Long
) derives SqlRow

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
final case class NewPostRow(
    boardId: String,
    threadKey: Long,
    threadSubject: String,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    createdAt: Long
) derives SqlRow

/**
  * スレ立て履歴（BBS_THREAD_TATESUGI）
  *
  * @param asn 自律システム番号
  * @param region 都道府県
  * @param device 端末情報
  * @param createdAt スレ立て時刻（Unixミリ秒）
  */
final case class ThreadTatesugiRow(asn: Option[Long], region: Option[String], device: Option[String], createdAt: Long) derives SqlRow

/**
  * 直近のスレ立てに同じグループの記録があるか
  *
  * @param byIspRange asnと都道府県の組が同じ記録の有無
  * @param byAsn asnが同じ記録の有無
  * @param byRegion 都道府県が同じ記録の有無
  * @param byDevice 端末情報が同じ記録の有無
  */
final case class ThreadTatesugiMatchRow(byIspRange: Boolean, byAsn: Boolean, byRegion: Boolean, byDevice: Boolean) derives SqlRow
