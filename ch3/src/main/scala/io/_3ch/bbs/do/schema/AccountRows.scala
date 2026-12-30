package io._3ch.bbs.durable.schema

import io._3ch.bbs.external.sql.SqlRow

/**
  * セッション
  *
  * 照合用のハッシュは含めない
  *
  * @param id セッションID
  * @param accountsId 内部アカウントID
  * @param clientTokensId 紐づく専ブラトークンのID
  * @param type 種類
  * @param userAgent User-Agent
  * @param isDisabled 無効化済みか
  * @param lastPosted 最終投稿時刻（Unixミリ秒）
  * @param createdAt 発行時刻（Unixミリ秒）
  * @param expiresAt 期限（Unixミリ秒）
  * @param revokedAt 失効時刻（Unixミリ秒）
  */
final case class SessionRow(
    id: String,
    accountsId: String,
    clientTokensId: Option[String],
    `type`: String,
    userAgent: Option[String],
    isDisabled: Boolean,
    lastPosted: Option[Long],
    createdAt: Long,
    expiresAt: Long,
    revokedAt: Option[Long]
) derives SqlRow

/**
  * 専ブラトークン
  *
  * 照合用のハッシュは含めない
  *
  * @param id トークンID
  * @param accountsId 内部アカウントID
  * @param userAgent 紐づけた専ブラのUser-Agent
  * @param scope 利用範囲
  * @param createdAt 発行時刻（Unixミリ秒）
  * @param expiresAt 期限（Unixミリ秒）
  * @param boundAt 専ブラに紐づけた時刻（Unixミリ秒）
  * @param revokedAt 失効時刻（Unixミリ秒）
  */
final case class ClientTokenRow(
    id: String,
    accountsId: String,
    userAgent: Option[String],
    scope: String,
    createdAt: Long,
    expiresAt: Long,
    boundAt: Option[Long],
    revokedAt: Option[Long]
) derives SqlRow

/**
  * アカウントの経験値
  *
  * @param postCount 現在のLvになってからの書き込み数
  * @param lvStartedAt 現在のLvになった時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class AccountExpRow(postCount: Int, lvStartedAt: Long, updatedAt: Long) derives SqlRow

/**
  * アカウントごとの投稿規制の状態
  *
  * @param lastPostedMessage 前回の投稿本文
  * @param lastPostedMessage2 前々回の投稿本文
  * @param lastCreatedSubject 前回のスレ立てのタイトル
  * @param lastCreatedMessage 前回のスレ立ての本文
  * @param lastPosted 最終投稿時刻（Unixミリ秒）
  * @param lastCreated 最終スレ立て時刻（Unixミリ秒）
  * @param recentlyPostsLengths 計測中の書き込み容量の合計
  * @param recentlyPostsCounts 計測中の書き込み数
  * @param recentlyThreadCreationsCounts 計測中のスレ立て数
  * @param recentlyPostsCountStarted 書き込みの計測開始時刻（Unixミリ秒）
  * @param recentlyThreadCreationsCountStarted スレ立ての計測開始時刻（Unixミリ秒）
  */
final case class AccountPostAuditRow(
    lastPostedMessage: Option[String],
    lastPostedMessage2: Option[String],
    lastCreatedSubject: Option[String],
    lastCreatedMessage: Option[String],
    lastPosted: Option[Long],
    lastCreated: Option[Long],
    recentlyPostsLengths: Int,
    recentlyPostsCounts: Int,
    recentlyThreadCreationsCounts: Int,
    recentlyPostsCountStarted: Option[Long],
    recentlyThreadCreationsCountStarted: Option[Long]
) derives SqlRow

/**
  * アカウントの最新投稿
  *
  * @param sessionsId セッションID
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param resNo レス番号
  * @param createdAt 書き込み時刻（Unixミリ秒）
  */
final case class LatestPostRow(sessionsId: Option[String], boardId: String, threadKey: Long, resNo: Int, createdAt: Long) derives SqlRow
