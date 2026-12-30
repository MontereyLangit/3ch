package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.repository.sql.{D1Sql, SqlParam, SqlRow, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 認証・アカウント・管理操作の記録のリポジトリ
  *
  * 同じ記録IDの追加は再送とみなして無視する
  *
  * @param sql LOGGING D1
  */
final class AuditLogRepository(sql: D1Sql) {

  /** セッションの記録を追加します */
  def add(log: SessionLog): Future[Unit] = insert("session_logs", log)

  /** 専ブラトークンの利用記録を追加します */
  def add(log: ClientTokenLog): Future[Unit] = insert("client_token_logs", log)

  /** アカウント操作の記録を追加します */
  def add(log: AccountLog): Future[Unit] = insert("account_logs", log)

  /** メール送信の記録を追加します */
  def add(log: MailSendLog): Future[Unit] = insert("mail_send_logs", log)

  /** 認証失敗の記録を追加します */
  def add(log: AuthFailedLog): Future[Unit] = insert("auth_failed_logs", log)

  /** 管理者操作の記録を追加します */
  def add(log: AdminAudit): Future[Unit] = insert("admin_audits", log)

  /**
    * アカウントのセッションの記録を新しい順に取得します
    *
    * @param accountId 内部アカウントID
    * @param limit 件数
    * @return セッションの記録
    */
  def findSessionLogs(accountId: String, limit: Int): Future[Vector[SessionLog]] =
    latest[SessionLog]("session_logs", "accounts_id = ?1", limit, accountId)

  /**
    * 専ブラトークンの利用記録を新しい順に取得します
    *
    * @param tokenId トークンID
    * @param limit 件数
    * @return 利用記録
    */
  def findClientTokenLogs(tokenId: String, limit: Int): Future[Vector[ClientTokenLog]] =
    latest[ClientTokenLog]("client_token_logs", "client_tokens_id = ?1", limit, tokenId)

  /**
    * アカウント操作の記録を新しい順に取得します
    *
    * @param accountId 内部アカウントID
    * @param limit 件数
    * @return アカウント操作の記録
    */
  def findAccountLogs(accountId: String, limit: Int): Future[Vector[AccountLog]] =
    latest[AccountLog]("account_logs", "accounts_id = ?1", limit, accountId)

  /**
    * メール認証の送信記録を新しい順に取得します
    *
    * @param verificationId メール認証ID
    * @param limit 件数
    * @return 送信記録
    */
  def findMailSendLogs(verificationId: String, limit: Int): Future[Vector[MailSendLog]] =
    latest[MailSendLog]("mail_send_logs", "email_verifications_id = ?1", limit, verificationId)

  /**
    * 管理者操作の記録を新しい順に取得します
    *
    * @param before この時刻より前を対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 管理者操作の記録
    */
  def findAdminAudits(before: Long, limit: Int): Future[Vector[AdminAudit]] =
    latest[AdminAudit]("admin_audits", "created_at < ?1", limit, before)

  /**
    * 対象ごとの管理者操作の記録を新しい順に取得します
    *
    * @param targetType 対象の種類
    * @param targetId 対象のID
    * @param limit 件数
    * @return 管理者操作の記録
    */
  def findAdminAuditsOf(targetType: String, targetId: String, limit: Int): Future[Vector[AdminAudit]] =
    latest[AdminAudit]("admin_audits", "target_type = ?1 AND target_id = ?2", limit, targetType, targetId)

  /**
    * IPの直近の認証失敗を数えます
    *
    * @param ip 接続元IP
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 失敗数
    */
  def countFailuresByIp(ip: String, since: Long): Future[Int] = countFailures("ip", ip, since)

  /**
    * アカウントの直近の認証失敗を数えます
    *
    * @param accountId 内部アカウントID
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 失敗数
    */
  def countFailuresByAccount(accountId: String, since: Long): Future[Int] = countFailures("accounts_id", accountId, since)

  /**
    * 古い記録を削除します
    *
    * @param before この時刻より前を対象にする（Unixミリ秒）
    * @param limit 1回に削除する件数（表ごと）
    */
  def deleteOld(before: Long, limit: Int): Future[Unit] = sql.batch(tables.map { table =>
    (s"DELETE FROM $table WHERE id IN (SELECT id FROM $table WHERE created_at < ?1 LIMIT ?2)", Seq[SqlParam](before, limit))
  }*).map(_ => ())

  /** 記録の表 */
  private val tables = Vector("session_logs", "client_token_logs", "account_logs", "mail_send_logs", "auth_failed_logs", "admin_audits")

  private def insert[A](table: String, log: A)(using SqlRow[A]): Future[Unit] =
    sql.insert(table, log, suffix = "ON CONFLICT(id) DO NOTHING").map(_ => ())

  private def latest[A](table: String, condition: String, limit: Int, params: SqlParam*)(using SqlRow[A]): Future[Vector[A]] = sql.all[A](
    s"SELECT ${SqlText.columns[A]()} FROM $table WHERE $condition ORDER BY created_at DESC LIMIT ?${params.length + 1}",
    (params :+ limit)*
  )

  private def countFailures(column: String, value: String, since: Long): Future[Int] = sql.values[Int](
    s"SELECT count(*) AS n FROM auth_failed_logs WHERE $column = ?1 AND created_at > ?2",
    value,
    since
  ).map(_.headOption.getOrElse(0))
}
