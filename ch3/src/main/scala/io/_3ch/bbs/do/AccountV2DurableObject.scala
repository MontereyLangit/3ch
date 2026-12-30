package io._3ch.bbs.durable

import io._3ch.bbs.domain.entity.{AccountPostAudit, ClientToken, LatestPost, Session}
import io._3ch.bbs.durable.schema.{AccountSchema, DurableSchema}
import io._3ch.bbs.durable.support.DurableAlarm
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState}
import io._3ch.bbs.repository.durable.{
  AccountExpRepository, AccountPostAuditRepository, ClientTokenRepository, LatestPostRepository, SessionRepository
}
import io._3ch.bbs.repository.sql.{DurableSql, SqlRow}
import io._3ch.bbs.repository.sql.EntityRows.given

import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * アカウントのセッション・専ブラトークン・投稿規制の状態を管理するDurable Object
  *
  * 1アカウントに1インスタンスが対応する
  * 引数と戻り値の行は、エンティティのフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  * セッションとトークンの照合用のハッシュは受け取るだけで、行には含めない
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("AccountV2DurableObject", "server")
class AccountV2DurableObject(state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  /** Account DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /** sessions表 */
  private val sessions = new SessionRepository(sql)

  /** client_tokens表 */
  private val tokens = new ClientTokenRepository(sql)

  /** account_exps表 */
  private val exps = new AccountExpRepository(sql)

  /** account_post_audits表 */
  private val audits = new AccountPostAuditRepository(sql)

  /** latest_posts表 */
  private val latestPosts = new LatestPostRepository(sql)

  /** 最新投稿に残す件数 */
  private val latestPostLimit = 100

  DurableSchema.migrate(sql, AccountSchema.migrations)

  /**
    * Webのセッションを発行します
    *
    * 上限を超えたセッションは発行の古い順に失効し、紐づく専ブラトークンも失効する
    *
    * @param session セッションの行
    * @param hash 照合用のハッシュ
    * @param limit 同時セッション数の上限
    */
  def issueSession(session: js.Dictionary[js.Any], hash: String, limit: Int): js.Promise[Unit] = {
    val decoded = SqlRow[Session].decode(session)
    sql.transaction {
      sessions.insert(decoded, hash)
      sessions.revokeExcess(decoded.createdAt, limit)
      tokens.revokeWithSessions(decoded.createdAt)
    }
    scheduleCleanup()
  }

  /**
    * 専ブラトークンを発行します
    *
    * 上限を超えたトークンは発行の古い順に失効し、紐づくセッションも失効する
    *
    * @param token 専ブラトークンの行
    * @param hash 照合用のハッシュ
    * @param limit 専ブラトークン数の上限
    */
  def issueClientToken(token: js.Dictionary[js.Any], hash: String, limit: Int): js.Promise[Unit] = {
    val decoded = SqlRow[ClientToken].decode(token)
    sql.transaction {
      tokens.insert(decoded, hash)
      tokens.revokeExcess(decoded.createdAt, limit)
      sessions.revokeWithTokens(decoded.createdAt)
    }
    scheduleCleanup()
  }

  /**
    * 専ブラトークンを専ブラに紐づけ、セッションを発行します
    *
    * 紐づけ済み、失効済み、期限切れのトークンでは発行しない
    * 上限を超えたトークンとセッションは発行の古い順に失効し、互いに紐づくものも失効する
    *
    * @param session 発行するセッションの行。client_tokens_id と user_agent を必ず持つこと
    * @param hash セッションの照合用のハッシュ
    * @param sessionLimit 同時セッション数の上限
    * @param tokenPerUaLimit 同じUser-Agentの専ブラトークン数の上限
    * @return Promise(発行したか)
    */
  def bindClientToken(session: js.Dictionary[js.Any], hash: String, sessionLimit: Int, tokenPerUaLimit: Int): js.Promise[Boolean] = {
    val decoded = SqlRow[Session].decode(session)
    val now = decoded.createdAt
    val bound = sql.transaction {
      decoded.clientTokensId.zip(decoded.userAgent).exists { case (tokenId, userAgent) =>
        val success = tokens.bind(tokenId, userAgent, now)
        if (success) {
          sessions.insert(decoded, hash)
          tokens.revokeExcessForUserAgent(userAgent, now, tokenPerUaLimit)
          sessions.revokeWithTokens(now)
          sessions.revokeExcess(now, sessionLimit)
          tokens.revokeWithSessions(now)
        }
        success
      }
    }
    scheduleCleanup().toFuture.map(_ => bound).toJSPromise
  }

  /** 照合用のハッシュからセッションを返します。無ければ空。期限切れと失効済みも返す */
  def findSession(hash: String): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(sessions.findByHash(hash).toList)

  /** 照合用のハッシュから専ブラトークンを返します。無ければ空。期限切れと失効済みも返す */
  def findClientToken(hash: String): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(tokens.findByHash(hash).toList)

  /** すべてのセッションを発行の新しい順に返します */
  def getSessions(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(sessions.findAll())

  /** すべての専ブラトークンを発行の新しい順に返します */
  def getClientTokens(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(tokens.findAll())

  /** セッションと、紐づく専ブラトークンを失効させます。失効済みなら false を返す */
  def revokeSession(id: String, now: Double): js.Promise[Boolean] = js.Promise.resolve[Boolean](sql.transaction {
    val revoked = sessions.revoke(id, now.toLong)
    tokens.revokeWithSessions(now.toLong)
    revoked
  })

  /** 専ブラトークンと、紐づくセッションを失効させます。失効済みなら false を返す */
  def revokeClientToken(id: String, now: Double): js.Promise[Boolean] = js.Promise.resolve[Boolean](sql.transaction {
    val revoked = tokens.revoke(id, now.toLong)
    sessions.revokeWithTokens(now.toLong)
    revoked
  })

  /**
    * 書き込みを記録します
    *
    * 投稿規制の状態を置き換え、経験値・最新投稿・セッションの最終投稿時刻を更新する
    *
    * @param audit 書き込み後の投稿規制の状態の行
    * @param post 投稿の行
    */
  def recordPost(audit: js.Dictionary[js.Any], post: js.Dictionary[js.Any]): js.Promise[Unit] = {
    val decodedAudit = SqlRow[AccountPostAudit].decode(audit)
    val decodedPost = SqlRow[LatestPost].decode(post)
    sql.transaction {
      audits.save(decodedAudit)
      exps.addPost(decodedPost.createdAt)
      latestPosts.add(decodedPost, latestPostLimit)
      decodedPost.sessionsId.foreach(sessions.updateLastPosted(_, decodedPost.createdAt))
    }
    js.Promise.resolve[Unit](())
  }

  /** 投稿規制の状態を返します。まだ書き込みが無ければ空 */
  def getPostAudit(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(audits.find().toList)

  /** 経験値を返します。まだ無ければ、now を現在のLvの開始時刻として作る */
  def getExp(now: Double): js.Promise[js.Dictionary[js.Any]] =
    js.Promise.resolve[js.Dictionary[js.Any]](encode(exps.findOrCreate(now.toLong)))

  /** Lvの変更に合わせて経験値を初期化します */
  def resetExp(now: Double): js.Promise[Unit] = Future(exps.reset(now.toLong)).toJSPromise

  /** 最新投稿を新しい順に返します。sessionId を渡すと、そのセッションの投稿だけを返す */
  def getLatestPosts(limit: Int, sessionId: js.UndefOr[String]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    rows(sessionId.fold(latestPosts.findLatest(limit))(latestPosts.findBySession(_, limit)))

  /** 期限切れのセッションと専ブラトークンを削除し、次の期限にアラームを設定します */
  def alarm(): js.Promise[Unit] = {
    val now = js.Date.now().toLong
    sql.transaction {
      sessions.deleteExpired(now)
      tokens.deleteExpired(now)
    }
    // セッションが残っている間はトークンを消せないので、過ぎた期限でアラームを繰り返さないように先の期限だけを見る
    DurableAlarm.schedule(state, tokens.nextExpiry(now)).toJSPromise
  }

  private def scheduleCleanup(): js.Promise[Unit] =
    DurableAlarm.schedule(state, tokens.nextExpiry(js.Date.now().toLong)).toJSPromise

  private def encode[A](value: A)(using codec: SqlRow[A]): js.Dictionary[js.Any] = codec.encode(value)

  private def rows[A](values: Seq[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](values.map(codec.encode).toJSArray)
}
