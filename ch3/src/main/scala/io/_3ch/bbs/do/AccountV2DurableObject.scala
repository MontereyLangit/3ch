package io._3ch.bbs.`do`

import io._3ch.bbs.`do`.schema.{AccountExpRow, AccountPostAuditRow, AccountSchema, ClientTokenRow, DurableSchema, LatestPostRow, SessionRow}
import io._3ch.bbs.`do`.support.{DurableAlarm, DurableSql}
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState}
import io._3ch.bbs.external.sql.{SqlRow, SqlText}

import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * アカウントのセッション・専ブラトークン・投稿規制の状態を管理するDurable Object
  *
  * 1アカウントに1インスタンスが対応する
  * 引数と戻り値の行は、行モデル（do/schema/）のフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  * セッションとトークンの照合用のハッシュは受け取るだけで、行には含めない
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("AccountV2DurableObject", "server")
class AccountV2DurableObject(state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  /** Account DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /**
    * sessions表から読む列
    *
    * 照合用のハッシュは含まない
    */
  private val sessionColumns = SqlText.columns[SessionRow]()

  /**
    * client_tokens表から読む列
    *
    * 照合用のハッシュは含まない
    */
  private val tokenColumns = SqlText.columns[ClientTokenRow]()

  /** latest_posts表から読む列 */
  private val latestPostColumns = SqlText.columns[LatestPostRow]()

  /** latest_posts表に残す件数 */
  private val latestPostLimit = 100

  /** 期限の過ぎた専ブラトークンを、本人が確かめられるように残す時間（ミリ秒、7日） */
  private val tokenRetention = 604800000L

  DurableSchema.migrate(sql, AccountSchema.migrations)

  /**
    * 専ブラトークンに紐づかないセッションを発行します
    *
    * 上限を超えたセッションは発行の古い順に失効し、紐づく専ブラトークンも失効する
    * 発行したセッション自身は失効しない
    * 置き換え元のセッションは戻り値に含めない
    *
    * @param session セッションの行
    * @param hash 照合用のハッシュ
    * @param limit 同時セッション数の上限
    * @param userAgentLimit 種類とUser-Agentが同じセッション数の上限
    * @param replacedId 上限を数える前に失効させる、置き換え元のセッションのID（省略時は無し）
    * @return Promise(上限を超えて失効させたセッションのID)
    */
  def issueSession(
      session: js.Dictionary[js.Any],
      hash: String,
      limit: Int,
      userAgentLimit: Int,
      replacedId: js.UndefOr[String]
  ): js.Promise[js.Array[String]] = {
    val decoded = SqlRow[SessionRow].decode(session)
    val revoked = sql.transaction {
      replacedId.foreach { id =>
        sql.execute("UPDATE sessions SET is_disabled = 1, revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL", id, decoded.createdAt)
      }
      insertSession(decoded, hash)
      val excess = revokeExcessSessions(decoded, limit, userAgentLimit)
      revokeTokensOfRevokedSessions(decoded.createdAt)
      excess
    }
    scheduleCleanup().toFuture.map(_ => revoked.toJSArray).toJSPromise
  }

  /**
    * 専ブラトークンを発行します
    *
    * 上限を超えたトークンは発行の古い順に失効し、紐づくセッションも失効する
    *
    * @param token 専ブラトークンの行
    * @param hash 照合用のハッシュ
    * @param limit 専ブラトークン数の上限
    * @return Promise(紐づくトークンと一緒に失効させたセッションのID)
    */
  def issueClientToken(token: js.Dictionary[js.Any], hash: String, limit: Int): js.Promise[js.Array[String]] = {
    val decoded = SqlRow[ClientTokenRow].decode(token)
    val revoked = sql.transaction {
      sql.insert("client_tokens", decoded, extra = Seq("token_hash" -> hash))
      revokeExcessTokens(decoded.id, decoded.createdAt, limit)
      revokeSessionsOfInactiveTokens(decoded.createdAt)
    }
    scheduleCleanup().toFuture.map(_ => revoked.toJSArray).toJSPromise
  }

  /**
    * 専ブラトークンを専ブラに紐づけ、セッションを発行します
    *
    * 紐づけ済み、失効済み、期限切れのトークンでは発行せず、undefinedを返す
    * 紐づけたトークンの期限は、セッションの期限にそろえる
    * 上限を超えたトークンとセッションは古い順に失効し、互いに紐づくものも失効する
    * session は client_tokens_id と user_agent を必ず持つこと
    *
    * @param session 発行するセッションの行
    * @param hash セッションの照合用のハッシュ
    * @param sessionLimit 同時セッション数の上限
    * @param userAgentLimit 同じUser-Agentのトークン数とセッション数の上限
    * @return Promise(上限を超えて失効させたセッションのID)
    */
  def bindClientToken(
      session: js.Dictionary[js.Any],
      hash: String,
      sessionLimit: Int,
      userAgentLimit: Int
  ): js.Promise[js.UndefOr[js.Array[String]]] = {
    val decoded = SqlRow[SessionRow].decode(session)
    val now = decoded.createdAt
    val revoked = sql.transaction {
      decoded.clientTokensId.zip(decoded.userAgent)
        .filter { case (tokenId, userAgent) => bindToken(tokenId, userAgent, now, decoded.expiresAt) }
        .map { case (tokenId, userAgent) =>
          insertSession(decoded, hash)
          revokeExcessTokensOfUserAgent(tokenId, userAgent, now, userAgentLimit)
          val orphaned = revokeSessionsOfInactiveTokens(now)
          val excess = revokeExcessSessions(decoded, sessionLimit, userAgentLimit)
          revokeTokensOfRevokedSessions(now)
          orphaned ++ excess
        }
    }
    scheduleCleanup().toFuture.map(_ => revoked.map(_.toJSArray).orUndefined).toJSPromise
  }

  /**
    * セッションの期限を延ばします
    *
    * 紐づく専ブラトークンの期限も同じ時刻にする
    * 失効済みと期限切れのセッションは変えず、期限を縮めることもしない
    *
    * @param id セッションID
    * @param now 現在時刻（Unixミリ秒）
    * @param expiresAt 新しい期限（Unixミリ秒）
    * @return Promise(延ばしたか)
    */
  def renewSession(id: String, now: Double, expiresAt: Double): js.Promise[Boolean] = js.Promise.resolve[Boolean](sql.transaction {
    val renewed = sql.values[String](
      "UPDATE sessions SET expires_at = ?3 WHERE id = ?1 AND is_disabled = 0 AND expires_at > ?2 AND expires_at < ?3 RETURNING id",
      id,
      now,
      expiresAt
    ).nonEmpty
    if (renewed) sql.execute(
      "UPDATE client_tokens SET expires_at = ?2 WHERE revoked_at IS NULL AND id = (SELECT client_tokens_id FROM sessions WHERE id = ?1)",
      id,
      expiresAt
    )
    renewed
  })

  /**
    * 照合用のハッシュからセッションを返します
    *
    * 無ければ空
    * 期限切れと失効済みも返す
    *
    * @param hash 照合用のハッシュ
    * @return Promise(セッションの行)
    */
  def findSession(hash: String): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[SessionRow](s"SELECT $sessionColumns FROM sessions WHERE session_hash = ?1", hash)
  )

  /**
    * 照合用のハッシュから専ブラトークンを返します
    *
    * 無ければ空
    * 期限切れと失効済みも返す
    *
    * @param hash 照合用のハッシュ
    * @return Promise(専ブラトークンの行)
    */
  def findClientToken(hash: String): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[ClientTokenRow](s"SELECT $tokenColumns FROM client_tokens WHERE token_hash = ?1", hash)
  )

  /**
    * すべてのセッションを発行の新しい順に返します
    *
    * @return Promise(セッションの行)
    */
  def getSessions(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[SessionRow](s"SELECT $sessionColumns FROM sessions ORDER BY created_at DESC, id DESC")
  )

  /**
    * すべての専ブラトークンを発行の新しい順に返します
    *
    * @return Promise(専ブラトークンの行)
    */
  def getClientTokens(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[ClientTokenRow](s"SELECT $tokenColumns FROM client_tokens ORDER BY created_at DESC, id DESC")
  )

  /**
    * セッションと、紐づく専ブラトークンを失効させます
    *
    * 失効済みか、該当するセッションが無ければ false を返す
    *
    * @param id セッションID
    * @param now 現在時刻（Unixミリ秒）
    * @return Promise(失効させたか)
    */
  def revokeSession(id: String, now: Double): js.Promise[Boolean] = js.Promise.resolve[Boolean](sql.transaction {
    val revoked = sql.values[String](
      "UPDATE sessions SET is_disabled = 1, revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING id",
      id,
      now
    ).nonEmpty
    revokeTokensOfRevokedSessions(now.toLong)
    revoked
  })

  /**
    * 専ブラトークンと、紐づくセッションを失効させます
    *
    * 失効済みか、該当するトークンが無ければ false を返す
    *
    * @param id トークンID
    * @param now 現在時刻（Unixミリ秒）
    * @return Promise(失効させたか)
    */
  def revokeClientToken(id: String, now: Double): js.Promise[Boolean] = js.Promise.resolve[Boolean](sql.transaction {
    val revoked = sql.values[String](
      "UPDATE client_tokens SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING id",
      id,
      now
    ).nonEmpty
    revokeSessionsOfInactiveTokens(now.toLong)
    revoked
  })

  /**
    * すべてのセッションと、すべての専ブラトークンを失効させます
    *
    * 未使用のトークンも失効させる
    * keepId を渡すと、そのセッションと紐づくトークンだけは残す
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param keepId 残すセッションのID（省略時はすべて失効）
    * @return Promise(失効させたセッションのID)
    */
  def revokeSessions(now: Double, keepId: js.UndefOr[String]): js.Promise[js.Array[String]] =
    js.Promise.resolve[js.Array[String]](sql.transaction {
      val kept = keepId.getOrElse("")
      val revoked = sql.values[String](
        "UPDATE sessions SET is_disabled = 1, revoked_at = ?1 WHERE revoked_at IS NULL AND id <> ?2 RETURNING id",
        now,
        kept
      )
      sql.execute(
        """UPDATE client_tokens SET revoked_at = ?1
WHERE revoked_at IS NULL AND id NOT IN (SELECT client_tokens_id FROM sessions WHERE id = ?2 AND client_tokens_id IS NOT NULL)""",
        now,
        kept
      )
      revoked
    }.toJSArray)

  /**
    * 書き込みを記録します
    *
    * 投稿規制の状態を置き換え、経験値・最新投稿・セッションの最終投稿時刻を更新する
    * latest_posts表に同じレスがあれば何も変えない
    *
    * @param audit 書き込み後の投稿規制の状態の行
    * @param post 投稿の行
    */
  def recordPost(audit: js.Dictionary[js.Any], post: js.Dictionary[js.Any]): js.Promise[Unit] = {
    val decodedAudit = SqlRow[AccountPostAuditRow].decode(audit)
    val decodedPost = SqlRow[LatestPostRow].decode(post)
    sql.transaction {
      // 同じレスの再配送では経験値・規制状態・セッションを一切変更しない
      val recorded = sql.values[Int](
        "SELECT 1 FROM latest_posts WHERE board_id = ?1 AND thread_key = ?2 AND res_no = ?3",
        decodedPost.boardId,
        decodedPost.threadKey,
        decodedPost.resNo
      ).nonEmpty
      if (!recorded) {
        savePostAudit(decodedAudit)
        sql.execute(
          """INSERT INTO account_exps(id, post_count, lv_started_at, updated_at) VALUES (1, 1, ?1, ?1)
  ON CONFLICT(id) DO UPDATE SET post_count = post_count + 1, updated_at = excluded.updated_at""",
          decodedPost.createdAt
        )
        addLatestPost(decodedPost)
        decodedPost.sessionsId.foreach { id =>
          sql.execute("UPDATE sessions SET last_posted = ?2 WHERE id = ?1 AND is_disabled = 0", id, decodedPost.createdAt)
        }
      }
    }
    js.Promise.resolve[Unit](())
  }

  /**
    * 投稿規制の状態を返します
    *
    * まだ書き込みが無ければ空
    *
    * @return Promise(投稿規制の状態の行)
    */
  def getPostAudit(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[AccountPostAuditRow](s"SELECT ${SqlText.columns[AccountPostAuditRow]()} FROM account_post_audits WHERE id = 1")
  )

  /**
    * 経験値を返します
    *
    * まだ無ければ、now を現在のLvの開始時刻として作る
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return Promise(経験値の行)
    */
  def getExp(now: Double): js.Promise[js.Dictionary[js.Any]] = {
    sql.execute("INSERT INTO account_exps(id, lv_started_at, updated_at) VALUES (1, ?1, ?1) ON CONFLICT(id) DO NOTHING", now)
    val exp = sql.all[AccountExpRow]("SELECT post_count, lv_started_at, updated_at FROM account_exps WHERE id = 1").headOption
      .getOrElse(AccountExpRow(0, now.toLong, now.toLong))
    js.Promise.resolve[js.Dictionary[js.Any]](SqlRow[AccountExpRow].encode(exp))
  }

  /**
    * Lvの変更に合わせて経験値を初期化します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def resetExp(now: Double): js.Promise[Unit] = Future {
    sql.execute(
      """INSERT INTO account_exps(id, lv_started_at, updated_at) VALUES (1, ?1, ?1)
ON CONFLICT(id) DO UPDATE SET post_count = 0, lv_started_at = excluded.lv_started_at, updated_at = excluded.updated_at""",
      now
    )
  }.toJSPromise

  /**
    * 最新投稿を新しい順に返します
    *
    * sessionId を渡すと、そのセッションの投稿だけを返す
    *
    * @param limit 件数の上限
    * @param sessionId セッションID（省略時は絞り込まない）
    * @return Promise(最新投稿の行)
    */
  def getLatestPosts(limit: Int, sessionId: js.UndefOr[String]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    rows(sessionId.fold(sql.all[LatestPostRow](s"SELECT $latestPostColumns FROM latest_posts ORDER BY id DESC LIMIT ?1", limit)) { id =>
      sql.all[LatestPostRow](s"SELECT $latestPostColumns FROM latest_posts WHERE sessions_id = ?1 ORDER BY id DESC LIMIT ?2", id, limit)
    })

  /**
    * 期限切れのセッションと専ブラトークンを削除し、次の期限にアラームを設定します
    *
    * 専ブラトークンは、期限から7日たち、紐づくセッションが無くなってから削除する
    */
  def alarm(): js.Promise[Unit] = {
    val now = js.Date.now().toLong
    sql.transaction {
      sql.execute("DELETE FROM sessions WHERE expires_at <= ?1", now)
      sql.execute(
        """DELETE FROM client_tokens
WHERE expires_at <= ?1 AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.client_tokens_id = client_tokens.id)""",
        now - tokenRetention
      )
    }
    // セッションが残っている間はトークンを消せないので、過ぎた期限でアラームを繰り返さないように先の期限だけを見る
    DurableAlarm.schedule(state, nextExpiry(now)).toJSPromise
  }

  private def scheduleCleanup(): js.Promise[Unit] =
    DurableAlarm.schedule(state, nextExpiry(js.Date.now().toLong)).toJSPromise

  private def insertSession(session: SessionRow, hash: String): Unit =
    sql.insert("sessions", session, extra = Seq("session_hash" -> hash))

  /**
    * 上限を超えた有効なセッションを、発行の古い順に失効させます
    *
    * 種類とUser-Agentが同じものの上限を先に当てる
    * 発行したばかりの issued は残す
    *
    * @param issued 発行したセッションの行
    * @param limit 同時セッション数の上限
    * @param userAgentLimit 種類とUser-Agentが同じセッション数の上限
    * @return 失効させたセッションのID
    */
  private def revokeExcessSessions(issued: SessionRow, limit: Int, userAgentLimit: Int): Vector[String] = {
    val sameUserAgent = sql.values[String](
      """UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE id IN (
  SELECT id FROM sessions WHERE is_disabled = 0 AND expires_at > ?1 AND type = ?4 AND user_agent = ?5
  ORDER BY id = ?3 DESC, created_at DESC, id DESC LIMIT -1 OFFSET ?2
) RETURNING id""",
      issued.createdAt,
      userAgentLimit,
      issued.id,
      issued.`type`,
      issued.userAgent
    )
    sameUserAgent ++ sql.values[String](
      """UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE id IN (
  SELECT id FROM sessions WHERE is_disabled = 0 AND expires_at > ?1 ORDER BY id = ?3 DESC, created_at DESC, id DESC LIMIT -1 OFFSET ?2
) RETURNING id""",
      issued.createdAt,
      limit,
      issued.id
    )
  }

  /**
    * 専ブラトークンが失効・期限切れのセッションを失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたセッションのID
    */
  private def revokeSessionsOfInactiveTokens(now: Long): Vector[String] = sql.values[String](
    """UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE revoked_at IS NULL
  AND client_tokens_id IN (SELECT id FROM client_tokens WHERE revoked_at IS NOT NULL OR expires_at <= ?1) RETURNING id""",
    now
  )

  /**
    * 専ブラトークンを専ブラに紐づけ、期限をセッションの期限にそろえます
    *
    * 紐づけ済み、失効済み、期限切れなら false
    *
    * @param id トークンID
    * @param userAgent 専ブラのUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @param expiresAt セッションの期限（Unixミリ秒）
    * @return 紐づけたか
    */
  private def bindToken(id: String, userAgent: String, now: Long, expiresAt: Long): Boolean = sql.values[String](
    """UPDATE client_tokens SET bound_at = ?2, user_agent = ?3, expires_at = ?4
WHERE id = ?1 AND bound_at IS NULL AND revoked_at IS NULL AND expires_at > ?2 RETURNING id""",
    id,
    now,
    userAgent,
    expiresAt
  ).nonEmpty

  /**
    * 上限を超えた有効な専ブラトークンを、発行の古い順に失効させます
    *
    * 発行したばかりの issuedId は残す
    *
    * @param issuedId 発行したトークンのID
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 専ブラトークン数の上限
    */
  private def revokeExcessTokens(issuedId: String, now: Long, limit: Int): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1
  ORDER BY id = ?3 DESC, created_at DESC, id DESC LIMIT -1 OFFSET ?2
)""",
    now,
    limit,
    issuedId
  )

  /**
    * 同じUser-Agentで上限を超えた有効な専ブラトークンを、紐づけの古い順に失効させます
    *
    * 紐づけたばかりの boundId は残す
    *
    * @param boundId 紐づけたトークンのID
    * @param userAgent 専ブラのUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 同じUser-Agentのトークン数の上限
    */
  private def revokeExcessTokensOfUserAgent(boundId: String, userAgent: String, now: Long, limit: Int): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE user_agent = ?3 AND revoked_at IS NULL AND expires_at > ?1
  ORDER BY id = ?4 DESC, bound_at DESC, id DESC LIMIT -1 OFFSET ?2
)""",
    now,
    limit,
    userAgent,
    boundId
  )

  /**
    * 失効したセッションに紐づく専ブラトークンを失効させます
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  private def revokeTokensOfRevokedSessions(now: Long): Unit = sql.execute(
    """UPDATE client_tokens SET revoked_at = ?1
WHERE revoked_at IS NULL
  AND id IN (SELECT client_tokens_id FROM sessions WHERE revoked_at IS NOT NULL AND client_tokens_id IS NOT NULL)""",
    now
  )

  /**
    * セッションの期限と専ブラトークンを削除する時刻から、now より後で最も早いものを返します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 時刻（Unixミリ秒）
    */
  private def nextExpiry(now: Long): Option[Long] = sql.values[Option[Long]](
    """SELECT min(expires_at) AS expires_at FROM (
  SELECT expires_at FROM sessions UNION ALL SELECT expires_at + ?2 FROM client_tokens
) WHERE expires_at > ?1""",
    now,
    tokenRetention
  ).headOption.flatten

  private def savePostAudit(audit: AccountPostAuditRow): Unit = {
    val assignments = SqlRow[AccountPostAuditRow].columns.map(name => s"$name = excluded.$name").mkString(", ")
    sql.insert("account_post_audits", audit, extra = Seq("id" -> 1), suffix = s"ON CONFLICT(id) DO UPDATE SET $assignments")
  }

  /**
    * 最新投稿を追加し、古い投稿を削除します
    *
    * 同じレスが既にあれば追加しない
    *
    * @param post 投稿の行
    */
  private def addLatestPost(post: LatestPostRow): Unit = {
    sql.insert("latest_posts", post, suffix = "ON CONFLICT(board_id, thread_key, res_no) DO NOTHING")
    sql.execute("DELETE FROM latest_posts WHERE id <= (SELECT id FROM latest_posts ORDER BY id DESC LIMIT 1 OFFSET ?1)", latestPostLimit)
  }

  private def rows[A](values: Seq[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](values.map(codec.encode).toJSArray)
}
