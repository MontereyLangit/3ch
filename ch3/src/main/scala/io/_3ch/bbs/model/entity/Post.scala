package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BoardId, ThreadKey, ThreadTitle}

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
  */
final case class Post(
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[ThreadTitle],
    createdAt: Long
)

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
final case class PosterLog(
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
)

/**
  * スレッド内の直近の書き込み数
  *
  * @param total 全体の件数
  * @param byAccount 同じアカウントの件数
  * @param byIp 同じIPの件数
  */
final case class ThreadPostCount(total: Int, byAccount: Int, byIp: Int)

/**
  * 全板の直近書き込み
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
  * @param copipeLevel copipeHashを求めた畳み込みレベル
  * @param copipeHash 畳み込んだ本文のMD5
  * @param accountId 内部アカウントID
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
final case class RecentPost(
    boardId: BoardId,
    threadKey: ThreadKey,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[ThreadTitle],
    copipeLevel: Option[Int],
    copipeHash: Option[String],
    accountId: Option[String],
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
)

/**
  * 全板の直近の書き込み数
  *
  * @param total 全体の件数
  * @param byAccount 同じアカウントの件数
  * @param byIp 同じIPの件数
  * @param byMessage 同じ本文（畳み込み後）の件数
  */
final case class RecentPostCount(total: Int, byAccount: Int, byIp: Int, byMessage: Int)
