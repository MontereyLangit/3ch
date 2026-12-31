package io._3ch.bbs.model.auth

import io._3ch.bbs.model.entity.{ClientToken, Session, SessionType}

/**
  * セッションと専ブラトークンの期限と、利用条件
  */
object SessionPolicy {

  /** 1日のミリ秒 */
  private val Day = 86400000L

  /** 未使用の専ブラトークンの有効期間（ミリ秒） */
  private val TokenLifetime = Day

  /** 1アカウントが24時間に発行できる専ブラトークンの数 */
  private val TokensPerDay = 10

  /**
    * セッションの期限を求めます
    *
    * 利用が続く限り延ばすので、最後の利用からの有効期間になる
    *
    * @param kind 種類
    * @param now 現在時刻（Unixミリ秒）
    * @return 期限（Unixミリ秒）
    */
  def sessionExpiry(kind: SessionType, now: Long): Long = now + lifetime(kind)

  /**
    * 専ブラトークンの期限を求めます
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 期限（Unixミリ秒）
    */
  def tokenExpiry(now: Long): Long = now + TokenLifetime

  /**
    * セッションを延長する場合の期限を求めます
    *
    * 書き込みを減らすため、前に延ばしてから1日以上たったときだけ延ばす
    *
    * @param session セッション
    * @param now 現在時刻（Unixミリ秒）
    * @return 新しい期限（Unixミリ秒）
    */
  def renewal(session: Session, now: Long): Option[Long] =
    Some(sessionExpiry(session.`type`, now)).filter(expiry => session.isActive(now) && expiry - session.expiresAt >= Day)

  /**
    * セッションを利用できない理由を求めます
    *
    * User-Agentの一致はWebのセッションにだけ求める
    * Client-ID認証では、認証時のUser-Agentとも一致すること
    *
    * @param session セッション
    * @param clientId Client-ID認証時のUser-Agent（正式登録の後はNone）
    * @param userAgent 要求のUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @return 利用できない理由
    */
  def check(session: Session, clientId: Option[String], userAgent: String, now: Long): Option[SessionRejection] = {
    val bound = Vector(session.userAgent, clientId).flatten
    if (session.isDisabled || session.revokedAt.nonEmpty) Some(SessionRejection.Revoked)
    else if (now >= session.expiresAt) Some(SessionRejection.Expired)
    else Option.when(session.`type` == SessionType.Web && !bound.forall(_ == userAgent))(SessionRejection.UserAgentMismatch)
  }

  /**
    * 専ブラトークンをこれ以上発行できないかを判定します
    *
    * @param createdAt 発行済みのトークンの発行時刻（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return 上限に達しているか
    */
  def tokenIssueExceeded(createdAt: Iterable[Long], now: Long): Boolean = createdAt.count(_ > now - Day) >= TokensPerDay

  private def lifetime(kind: SessionType): Long = kind match {
    case SessionType.Web    => 30 * Day
    case SessionType.Client => 90 * Day
  }
}

/**
  * 本人に見せる専ブラトークンの状態
  *
  * @param code APIの応答に使う値
  */
enum ClientTokenState(val code: String) {

  /** まだどの専ブラでも使っていない */
  case Unused extends ClientTokenState("unused")

  /** 専ブラに連携している */
  case Linked extends ClientTokenState("linked")

  /** 期限切れ */
  case Expired extends ClientTokenState("expired")

  /** 失効済み */
  case Revoked extends ClientTokenState("revoked")
}

/**
  * 専ブラトークンの状態の判定
  */
object ClientTokenState {

  /**
    * トークンの状態を求めます
    *
    * 失効と期限切れの両方に当たるときは失効を優先する
    *
    * @param token 専ブラトークン
    * @param now 現在時刻（Unixミリ秒）
    * @return 状態
    */
  def of(token: ClientToken, now: Long): ClientTokenState =
    if (token.revokedAt.nonEmpty) Revoked
    else if (now >= token.expiresAt) Expired
    else if (token.boundAt.nonEmpty) Linked
    else Unused
}

/**
  * セッションを利用できない理由
  *
  * @param code ログに保存する値
  */
enum SessionRejection(val code: String) {

  /** 壊れているか、改竄されている */
  case Malformed extends SessionRejection("session_malformed")

  /** 保存されていない */
  case NotFound extends SessionRejection("session_not_found")

  /** 期限切れ */
  case Expired extends SessionRejection("session_expired")

  /** 失効済み */
  case Revoked extends SessionRejection("session_revoked")

  /** 認証したときとUser-Agentが違う */
  case UserAgentMismatch extends SessionRejection("session_user_agent_mismatch")
}

/**
  * 専ブラトークンを利用できない理由
  *
  * @param code ログに保存する値
  */
enum ClientTokenRejection(val code: String) {

  /** 壊れているか、改竄されている */
  case Malformed extends ClientTokenRejection("token_malformed")

  /** 保存されていない */
  case NotFound extends ClientTokenRejection("token_not_found")

  /** 期限切れ */
  case Expired extends ClientTokenRejection("token_expired")

  /** 失効済み */
  case Revoked extends ClientTokenRejection("token_revoked")

  /** 引換済み */
  case AlreadyUsed extends ClientTokenRejection("token_already_used")

  /** アカウントが停止中か、削除済みか、認証手段を持たない */
  case AccountUnavailable extends ClientTokenRejection("account_unavailable")

  /** User-Agentが無い */
  case UserAgentMissing extends ClientTokenRejection("user_agent_missing")

  /** 失敗や発行が多すぎる */
  case RateLimited extends ClientTokenRejection("rate_limited")
}

/**
  * 専ブラトークンの引換の可否の判定
  */
object ClientTokenRejection {

  /**
    * トークンの状態から、引き換えられない理由を求めます
    *
    * @param token 専ブラトークン
    * @param now 現在時刻（Unixミリ秒）
    * @return 引き換えられない理由
    */
  def check(token: ClientToken, now: Long): Option[ClientTokenRejection] =
    if (token.revokedAt.nonEmpty) Some(Revoked)
    else if (token.boundAt.nonEmpty) Some(AlreadyUsed)
    else Option.when(now >= token.expiresAt)(Expired)
}
