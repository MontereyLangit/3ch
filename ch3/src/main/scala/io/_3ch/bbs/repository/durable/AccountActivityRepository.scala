package io._3ch.bbs.repository.durable

import io._3ch.bbs.domain.entity.{AccountExp, AccountPostAudit, LatestPost, OutboxEvent}
import io._3ch.bbs.repository.sql.{DurableSql, SqlRow, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given

/**
  * Account DOのaccount_exps表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class AccountExpRepository(sql: DurableSql) {

  /**
    * 経験値を取得します
    *
    * まだ無ければ、現在のLvがnowに始まったものとして作る
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 経験値
    */
  def findOrCreate(now: Long): AccountExp = {
    sql.execute("INSERT INTO account_exps(id, lv_started_at, updated_at) VALUES (1, ?1, ?1) ON CONFLICT(id) DO NOTHING", now)
    sql.all[AccountExp]("SELECT post_count, lv_started_at, updated_at FROM account_exps WHERE id = 1").headOption
      .getOrElse(AccountExp(0, now, now))
  }

  /**
    * 書き込み数を1つ加算します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def addPost(now: Long): Unit = sql.execute(
    """INSERT INTO account_exps(id, post_count, lv_started_at, updated_at) VALUES (1, 1, ?1, ?1)
ON CONFLICT(id) DO UPDATE SET post_count = post_count + 1, updated_at = excluded.updated_at""",
    now
  )

  /**
    * Lvの変更に合わせて経験値を初期化します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def reset(now: Long): Unit = sql.execute(
    """INSERT INTO account_exps(id, lv_started_at, updated_at) VALUES (1, ?1, ?1)
ON CONFLICT(id) DO UPDATE SET post_count = 0, lv_started_at = excluded.lv_started_at, updated_at = excluded.updated_at""",
    now
  )
}

/**
  * Account DOのaccount_post_audits表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class AccountPostAuditRepository(sql: DurableSql) {

  /** 投稿規制の状態を取得します。まだ無ければNone */
  def find(): Option[AccountPostAudit] =
    sql.all[AccountPostAudit](s"SELECT ${SqlText.columns[AccountPostAudit]()} FROM account_post_audits WHERE id = 1").headOption

  /**
    * 投稿規制の状態を保存します
    *
    * @param audit 投稿規制の状態
    */
  def save(audit: AccountPostAudit): Unit = {
    val assignments = SqlRow[AccountPostAudit].columns.map(name => s"$name = excluded.$name").mkString(", ")
    sql.insert("account_post_audits", audit, extra = Seq("id" -> 1), suffix = s"ON CONFLICT(id) DO UPDATE SET $assignments")
  }
}

/**
  * Account DOのlatest_posts表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class LatestPostRepository(sql: DurableSql) {
  private val columns = SqlText.columns[LatestPost]()

  /**
    * 投稿を追加し、古い投稿を削除します
    *
    * 同じレスが既にあれば追加しない
    *
    * @param post 投稿
    * @param keep 残す件数
    */
  def add(post: LatestPost, keep: Int): Unit = {
    sql.insert("latest_posts", post, suffix = "ON CONFLICT(board_id, thread_key, res_no) DO NOTHING")
    sql.execute("DELETE FROM latest_posts WHERE id <= (SELECT id FROM latest_posts ORDER BY id DESC LIMIT 1 OFFSET ?1)", keep)
  }

  /**
    * アカウントの最新投稿を新しい順に取得します
    *
    * @param limit 件数
    * @return 投稿
    */
  def findLatest(limit: Int): Vector[LatestPost] =
    sql.all[LatestPost](s"SELECT $columns FROM latest_posts ORDER BY id DESC LIMIT ?1", limit)

  /**
    * セッションの最新投稿を新しい順に取得します
    *
    * @param sessionId セッションID
    * @param limit 件数
    * @return 投稿
    */
  def findBySession(sessionId: String, limit: Int): Vector[LatestPost] =
    sql.all[LatestPost](s"SELECT $columns FROM latest_posts WHERE sessions_id = ?1 ORDER BY id DESC LIMIT ?2", sessionId, limit)
}

/**
  * Account DOのoutbox_events表のリポジトリ
  *
  * @param sql Account DOのSQLite
  */
final class OutboxRepository(sql: DurableSql) {

  /**
    * イベントを登録します
    *
    * @param event イベント
    */
  def insert(event: OutboxEvent): Unit = sql.insert("outbox_events", event)

  /**
    * 送る時刻になったイベントを取得します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 件数
    * @return 送る時刻の早い順のイベント
    */
  def findDue(now: Long, limit: Int): Vector[OutboxEvent] = sql.all[OutboxEvent](
    s"SELECT ${SqlText.columns[OutboxEvent]()} FROM outbox_events WHERE next_attempt_at <= ?1 ORDER BY next_attempt_at, id LIMIT ?2",
    now,
    limit
  )

  /**
    * 失敗を記録し、次に送る時刻を設定します
    *
    * @param id イベントID
    * @param nextAttemptAt 次に送る時刻（Unixミリ秒）
    */
  def retryAt(id: String, nextAttemptAt: Long): Unit =
    sql.execute("UPDATE outbox_events SET attempts = attempts + 1, next_attempt_at = ?2 WHERE id = ?1", id, nextAttemptAt)

  /**
    * 送り終えたイベントを削除します
    *
    * @param id イベントID
    */
  def delete(id: String): Unit = sql.execute("DELETE FROM outbox_events WHERE id = ?1", id)

  /** 次に送る時刻を取得します。イベントが無ければNone */
  def nextAttemptAt(): Option[Long] =
    sql.values[Option[Long]]("SELECT min(next_attempt_at) AS next_at FROM outbox_events").headOption.flatten
}
