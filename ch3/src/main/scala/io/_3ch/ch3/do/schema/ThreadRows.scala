package io._3ch.ch3.`do`.schema

import io._3ch.ch3.external.sql.SqlRow

/**
  * レス
  *
  * @param resNo レス番号
  * @param name 名前欄
  * @param mail メール欄
  * @param date 日付欄の表示文字列
  * @param id ID欄の表示文字列
  * @param message 本文
  * @param subject スレッドタイトル（>>1のみ）
  * @param createdAt 書き込み時刻（Unixミリ秒）
  * @param objectId 連合から届いた投稿のActivityPubのObject ID
  * @param isRevised 保存した後に表示内容を変えたか
  */
final case class PostRow(
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[String],
    createdAt: Long,
    objectId: Option[String],
    isRevised: Boolean
) derives SqlRow

/**
  * 投稿者情報
  *
  * @param resNo レス番号
  * @param accountId 内部アカウントID
  * @param sessionsId セッションID
  * @param actorId ActivityPubのActor URI
  * @param ip 接続元IP（連合からの投稿はNone）
  * @param clientPort 接続元ポート
  * @param serverIp 接続先IP
  * @param serverPort 接続先ポート
  * @param asn 自律システム番号
  * @param country 国
  * @param region 都道府県
  * @param devicesId 端末ID
  * @param userAgent User-Agent
  * @param createdAt 書き込み時刻（Unixミリ秒）
  * @param expiresAt 保存期限（Unixミリ秒）
  */
final case class PosterLogRow(
    resNo: Int,
    accountId: Option[String],
    sessionsId: Option[String],
    actorId: Option[String],
    ip: Option[String],
    clientPort: Option[Int],
    serverIp: Option[String],
    serverPort: Option[Int],
    asn: Option[Long],
    country: Option[String],
    region: Option[String],
    devicesId: Option[String],
    userAgent: Option[String],
    createdAt: Long,
    expiresAt: Long
) derives SqlRow

/**
  * スレッド内の直近の書き込み数
  *
  * @param total 全体の件数
  * @param byAccount 同じアカウントの件数
  * @param byIp 同じIPの件数
  */
final case class ThreadPostCountRow(total: Int, byAccount: Int, byIp: Int) derives SqlRow

/**
  * Thread DOが持つスレッドの付帯情報
  *
  * @param pvCount PV数
  * @param status 状態
  */
final case class ThreadMetaRow(pvCount: Int, status: String) derives SqlRow

/**
  * レスを追記できるかを決めるスレッドの状態
  *
  * @param status 状態
  * @param lastResNo 最後のレス番号（レスが無ければ0）
  */
final case class ThreadStateRow(status: String, lastResNo: Int) derives SqlRow
