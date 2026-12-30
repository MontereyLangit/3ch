package io._3ch.bbs.repository.durable

import io._3ch.bbs.domain.entity.{ClientToken, Session}
import io._3ch.bbs.repository.sql.{DurableSql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given

/**
  * Account DOのsessions表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class SessionRepository(sql: DurableSql) {
  private val columns = SqlText.columns[Session]()

  /**
    * セッションを追加します
    *
    * @param session セッション
    * @param hash 照合用のハッシュ
    */
  def insert(session: Session, hash: String): Unit =
    sql.insert("sessions", session, extra = Seq("session_hash" -> hash))

  /**
    * 照合用のハッシュからセッションを取得します
    *
    * @param hash 照合用のハッシュ
    * @return セッション
    */
  def findByHash(hash: String): Option[Session] =
    sql.all[Session](s"SELECT $columns FROM sessions WHERE session_hash = ?1", hash).headOption

  /** すべてのセッションを発行の新しい順に取得します */
  def findAll(): Vector[Session] = sql.all[Session](s"SELECT $columns FROM sessions ORDER BY created_at DESC, id DESC")

  /**
    * 最終投稿時刻を更新します
    *
    * @param id セッションID
    * @param postedAt 投稿時刻（Unixミリ秒）
    */
  def updateLastPosted(id: String, postedAt: Long): Unit =
    sql.execute("UPDATE sessions SET last_posted = ?2 WHERE id = ?1 AND is_disabled = 0", id, postedAt)

  /**
    * セッションを失効させます
    *
    * @param id セッションID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revoke(id: String, now: Long): Boolean = sql.values[String](
    "UPDATE sessions SET is_disabled = 1, revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING id",
    id,
    now
  ).nonEmpty

  /**
    * 上限を超えた有効なセッションを、発行の古い順に失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 残す数
    */
  def revokeExcess(now: Long, limit: Int): Unit = sql.execute(
    """UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE id IN (
  SELECT id FROM sessions WHERE is_disabled = 0 AND expires_at > ?1 ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)""",
    now,
    limit
  )

  /**
    * 専ブラトークンが失効・期限切れのセッションを失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def revokeWithTokens(now: Long): Unit = sql.execute(
    """UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE revoked_at IS NULL
  AND client_tokens_id IN (SELECT id FROM client_tokens WHERE revoked_at IS NOT NULL OR expires_at <= ?1)""",
    now
  )

  /**
    * 期限切れのセッションを削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def deleteExpired(now: Long): Unit = sql.execute("DELETE FROM sessions WHERE expires_at <= ?1", now)
}

/**
  * Account DOのclient_tokens表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class ClientTokenRepository(sql: DurableSql) {
  private val columns = SqlText.columns[ClientToken]()

  /**
    * 専ブラトークンを追加します
    *
    * @param token 専ブラトークン
    * @param hash 照合用のハッシュ
    */
  def insert(token: ClientToken, hash: String): Unit =
    sql.insert("client_tokens", token, extra = Seq("token_hash" -> hash))

  /**
    * 照合用のハッシュから専ブラトークンを取得します
    *
    * @param hash 照合用のハッシュ
    * @return 専ブラトークン
    */
  def findByHash(hash: String): Option[ClientToken] =
    sql.all[ClientToken](s"SELECT $columns FROM client_tokens WHERE token_hash = ?1", hash).headOption

  /** すべての専ブラトークンを発行の新しい順に取得します */
  def findAll(): Vector[ClientToken] = sql.all[ClientToken](s"SELECT $columns FROM client_tokens ORDER BY created_at DESC, id DESC")

  /**
    * 専ブラトークンを専ブラに紐づけます
    *
    * 紐づけ済み、失効済み、期限切れのトークンには紐づけない
    *
    * @param id トークンID
    * @param userAgent 専ブラのUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @return 紐づけたか
    */
  def bind(id: String, userAgent: String, now: Long): Boolean = sql.values[String](
    """UPDATE client_tokens SET bound_at = ?2, user_agent = ?3
WHERE id = ?1 AND bound_at IS NULL AND revoked_at IS NULL AND expires_at > ?2 RETURNING id""",
    id,
    now,
    userAgent
  ).nonEmpty

  /**
    * 専ブラトークンを失効させます
    *
    * @param id トークンID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revoke(id: String, now: Long): Boolean =
    sql.values[String]("UPDATE client_tokens SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING id", id, now).nonEmpty

  /**
    * 上限を超えた有効なトークンを、発行の古い順に失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 残す数
    */
  def revokeExcess(now: Long, limit: Int): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1 ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)""",
    now,
    limit
  )

  /**
    * 同じUser-Agentで上限を超えた有効なトークンを、発行の古い順に失効させます
    *
    * @param userAgent 専ブラのUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 残す数
    */
  def revokeExcessForUserAgent(userAgent: String, now: Long, limit: Int): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE user_agent = ?3 AND revoked_at IS NULL AND expires_at > ?1
  ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)""",
    now,
    limit,
    userAgent
  )

  /**
    * 失効したセッションに紐づくトークンを失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def revokeWithSessions(now: Long): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE revoked_at IS NULL
  AND id IN (SELECT client_tokens_id FROM sessions WHERE revoked_at IS NOT NULL AND client_tokens_id IS NOT NULL)""",
    now
  )

  /**
    * セッションが残っていない期限切れのトークンを削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def deleteExpired(now: Long): Unit = sql.execute(
    """DELETE FROM client_tokens
WHERE expires_at <= ?1 AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.client_tokens_id = client_tokens.id)""",
    now
  )

  /**
    * セッションとトークンの期限のうち、nowより後で最も早いものを取得します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 期限（Unixミリ秒）
    */
  def nextExpiry(now: Long): Option[Long] = sql.values[Option[Long]](
    """SELECT min(expires_at) AS expires_at FROM (
  SELECT expires_at FROM sessions UNION ALL SELECT expires_at FROM client_tokens
) WHERE expires_at > ?1""",
    now
  ).headOption.flatten
}
