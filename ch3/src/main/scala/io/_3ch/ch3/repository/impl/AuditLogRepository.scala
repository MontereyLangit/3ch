package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.sql.{SqlParam, SqlRow, SqlText}
import EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 認証・アカウント・管理操作の記録のリポジトリ
  *
  * 同じ記録IDの追加は再送とみなして無視する
  */
object AuditLogRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.LOGGING_DB)

  /**
    * セッションの記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: SessionLog): Future[Unit] = insert(env, "session_logs", log)

  /**
    * 専ブラトークンの利用記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: ClientTokenLog): Future[Unit] = insert(env, "client_token_logs", log)

  /**
    * アカウント操作の記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: AccountLog): Future[Unit] = insert(env, "account_logs", log)

  /**
    * メール送信の記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: MailSendLog): Future[Unit] = insert(env, "mail_send_logs", log)

  /**
    * 認証失敗の記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: AuthFailedLog): Future[Unit] = insert(env, "auth_failed_logs", log)

  /**
    * 管理者操作の記録を追加します
    *
    * @param env Workersの実行環境
    * @param log 記録
    */
  def add(env: WorkerEnv)(log: AdminAudit): Future[Unit] = insert(env, "admin_audits", log)

  /**
    * アカウントのセッションの記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param limit 件数
    * @return セッションの記録
    */
  def listSessionLogs(env: WorkerEnv)(accountId: String, limit: Int): Future[Vector[SessionLog]] =
    latest[SessionLog](env, "session_logs", "accounts_id = ?1", limit, accountId)

  /**
    * 専ブラトークンの利用記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param tokenId トークンID
    * @param limit 件数
    * @return 利用記録
    */
  def listClientTokenLogs(env: WorkerEnv)(tokenId: String, limit: Int): Future[Vector[ClientTokenLog]] =
    latest[ClientTokenLog](env, "client_token_logs", "client_tokens_id = ?1", limit, tokenId)

  /**
    * アカウント操作の記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param limit 件数
    * @return アカウント操作の記録
    */
  def listAccountLogs(env: WorkerEnv)(accountId: String, limit: Int): Future[Vector[AccountLog]] =
    latest[AccountLog](env, "account_logs", "accounts_id = ?1", limit, accountId)

  /**
    * メール認証の送信記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param verificationId メール認証ID
    * @param limit 件数
    * @return 送信記録
    */
  def listMailSendLogs(env: WorkerEnv)(verificationId: String, limit: Int): Future[Vector[MailSendLog]] =
    latest[MailSendLog](env, "mail_send_logs", "email_verifications_id = ?1", limit, verificationId)

  /**
    * 管理者操作の記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param before この時刻より前を対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 管理者操作の記録
    */
  def listAdminAudits(env: WorkerEnv)(before: Long, limit: Int): Future[Vector[AdminAudit]] =
    latest[AdminAudit](env, "admin_audits", "created_at < ?1", limit, before)

  /**
    * 対象ごとの管理者操作の記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param targetType 対象の種類
    * @param targetId 対象のID
    * @param limit 件数
    * @return 管理者操作の記録
    */
  def listAdminAuditsOf(env: WorkerEnv)(targetType: String, targetId: String, limit: Int): Future[Vector[AdminAudit]] =
    latest[AdminAudit](env, "admin_audits", "target_type = ?1 AND target_id = ?2", limit, targetType, targetId)

  /**
    * 接続元の直近の認証失敗を数えます
    *
    * @param env Workersの実行環境
    * @param keyIp 接続元のIPキー（[[io._3ch.ch3.model.posting.KeyIp.of]]）
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param excluded 数えない理由のコード
    * @return 失敗数
    */
  def countFailuresByIp(env: WorkerEnv)(keyIp: String, since: Long, excluded: Vector[String]): Future[Int] = {
    val reasons = excluded.indices.map(index => s"?${index + 3}").mkString(", ")
    count(
      env,
      "auth_failed_logs",
      s"$sameNetwork AND created_at > ?2 AND reason NOT IN ($reasons)",
      Seq[SqlParam](keyIp, since) ++ excluded*
    )
  }

  /**
    * アカウントの直近の認証失敗を数えます
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 失敗数
    */
  def countFailuresByAccount(env: WorkerEnv)(accountId: String, since: Long): Future[Int] =
    count(env, "auth_failed_logs", "accounts_id = ?1 AND created_at > ?2", accountId, since)

  /**
    * 接続元の直近のセッションの記録を、出来事と認証手段で絞って数えます
    *
    * @param env Workersの実行環境
    * @param keyIp 接続元のIPキー（[[io._3ch.ch3.model.posting.KeyIp.of]]）
    * @param event 出来事
    * @param authMethod 認証手段
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 記録の数
    */
  def countSessionLogsByIp(env: WorkerEnv)(keyIp: String, event: String, authMethod: String, since: Long): Future[Int] =
    count(env, "session_logs", s"$sameNetwork AND created_at > ?2 AND event = ?3 AND auth_method = ?4", keyIp, since, event, authMethod)

  /**
    * 接続元の直近の専ブラトークンの利用失敗を数えます
    *
    * @param env Workersの実行環境
    * @param keyIp 接続元のIPキー（[[io._3ch.ch3.model.posting.KeyIp.of]]）
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 失敗数
    */
  def countClientTokenFailuresByIp(env: WorkerEnv)(keyIp: String, since: Long): Future[Int] =
    count(env, "client_token_logs", s"$sameNetwork AND created_at > ?2 AND result = 'failure'", keyIp, since)

  /**
    * 古い記録を削除します
    *
    * @param env Workersの実行環境
    * @param before この時刻より前を対象にする（Unixミリ秒）
    * @param limit 1回に削除する件数（表ごと）
    */
  def deleteOld(env: WorkerEnv)(before: Long, limit: Int): Future[Unit] = sql(env).batch(tables.map { table =>
    (s"DELETE FROM $table WHERE id IN (SELECT id FROM $table WHERE created_at < ?1 LIMIT ?2)", Seq[SqlParam](before, limit))
  }*).map(_ => ())

  /** 記録の表 */
  private val tables = Vector("session_logs", "client_token_logs", "account_logs", "mail_send_logs", "auth_failed_logs", "admin_audits")

  private def insert[A](env: WorkerEnv, table: String, log: A)(using SqlRow[A]): Future[Unit] =
    sql(env).insert(table, log, suffix = "ON CONFLICT(id) DO NOTHING").map(_ => ())

  private def latest[A](env: WorkerEnv, table: String, condition: String, limit: Int, params: SqlParam*)(using
      SqlRow[A]
  ): Future[Vector[A]] = sql(env).all[A](
    s"SELECT ${SqlText.columns[A]()} FROM $table WHERE $condition ORDER BY created_at DESC LIMIT ?${params.length + 1}",
    (params :+ limit)*
  )

  /**
    * 接続元のIPキーが ?1 と同じである条件
    *
    * IPv6はIPキーに続く4ブロックを問わない
    * LIKEではインデックスを使えないので、コロンで始まる続きを文字の範囲で指定する（セミコロンはコロンの次の文字）
    */
  private val sameNetwork = "(ip = ?1 OR (ip > ?1 || ':' AND ip < ?1 || ';'))"

  private def count(env: WorkerEnv, table: String, condition: String, params: SqlParam*): Future[Int] =
    sql(env).values[Int](s"SELECT count(*) AS n FROM $table WHERE $condition", params*).map(_.headOption.getOrElse(0))
}
