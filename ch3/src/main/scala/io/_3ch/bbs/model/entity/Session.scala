package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BoardId, ThreadKey}

/**
  * セッションの種類
  *
  * @param code 保存する値
  */
enum SessionType(val code: String) {

  /** ブラウザ */
  case Web extends SessionType("web")

  /** 専ブラ */
  case Client extends SessionType("client")
}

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
final case class Session(
    id: String,
    accountsId: String,
    clientTokensId: Option[String],
    `type`: SessionType,
    userAgent: Option[String],
    isDisabled: Boolean,
    lastPosted: Option[Long],
    createdAt: Long,
    expiresAt: Long,
    revokedAt: Option[Long]
) {

  /**
    * セッションが有効かを判定します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 有効か
    */
  def isActive(now: Long): Boolean = !isDisabled && revokedAt.isEmpty && now < expiresAt
}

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
final case class ClientToken(
    id: String,
    accountsId: String,
    userAgent: Option[String],
    scope: String,
    createdAt: Long,
    expiresAt: Long,
    boundAt: Option[Long],
    revokedAt: Option[Long]
) {

  /**
    * 専ブラに紐づけられるかを判定します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 紐づけられるか
    */
  def isBindable(now: Long): Boolean = boundAt.isEmpty && revokedAt.isEmpty && now < expiresAt
}

/**
  * アカウントの経験値
  *
  * @param postCount 現在のLvになってからの書き込み数
  * @param lvStartedAt 現在のLvになった時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class AccountExp(postCount: Int, lvStartedAt: Long, updatedAt: Long)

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
final case class AccountPostAudit(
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
)

/**
  * アカウントの最新投稿
  *
  * @param sessionsId セッションID
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param resNo レス番号
  * @param createdAt 書き込み時刻（Unixミリ秒）
  */
final case class LatestPost(sessionsId: Option[String], boardId: BoardId, threadKey: ThreadKey, resNo: Int, createdAt: Long)

/**
  * D1への反映を待つイベント
  *
  * @param id イベントID
  * @param type 種類
  * @param payloadJson 内容（認証情報の原文を含めないこと）
  * @param createdAt 登録時刻（Unixミリ秒）
  * @param nextAttemptAt 次に送る時刻（Unixミリ秒）
  * @param attempts 失敗回数
  */
final case class OutboxEvent(id: String, `type`: String, payloadJson: String, createdAt: Long, nextAttemptAt: Long, attempts: Int)
