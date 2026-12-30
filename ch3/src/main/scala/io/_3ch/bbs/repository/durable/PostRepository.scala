package io._3ch.bbs.repository.durable

import io._3ch.bbs.domain.entity.{Post, PosterLog, ThreadMeta, ThreadPostCount, ThreadStatus}
import io._3ch.bbs.repository.sql.{DurableSql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given

/**
  * Thread DOのposts表のリポジトリ
  *
  * @param sql Thread DOのSQLite
  */
final class PostRepository(sql: DurableSql) {
  private val columns = SqlText.columns[Post]()

  /** 次のレス番号を取得します。スレッドが無ければ1 */
  def nextResNo(): Int = sql.values[Int]("SELECT coalesce(max(res_no), 0) + 1 AS next_res_no FROM posts").headOption.getOrElse(1)

  /**
    * レスを追加します
    *
    * @param post レス
    */
  def insert(post: Post): Unit = sql.insert("posts", post)

  /** すべてのレスをレス番号順に取得します */
  def findAll(): Vector[Post] = sql.all[Post](s"SELECT $columns FROM posts ORDER BY res_no")

  /**
    * 範囲のレスをレス番号順に取得します
    *
    * @param from 先頭のレス番号
    * @param to 末尾のレス番号
    * @return レス
    */
  def findBetween(from: Int, to: Int): Vector[Post] =
    sql.all[Post](s"SELECT $columns FROM posts WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no", from, to)

  /**
    * 最新のレスをレス番号順に取得します
    *
    * @param limit 件数
    * @return レス
    */
  def findLatest(limit: Int): Vector[Post] =
    sql.all[Post](s"SELECT $columns FROM posts ORDER BY res_no DESC LIMIT ?1", limit).reverse

  /**
    * レスの表示内容を差し替えます
    *
    * スレッドタイトルと書き込み時刻は変えない
    *
    * @param post 差し替え後のレス
    * @return 差し替えたか
    */
  def replace(post: Post): Boolean = sql.values[Int](
    "UPDATE posts SET name = ?2, mail = ?3, date = ?4, id = ?5, message = ?6 WHERE res_no = ?1 RETURNING res_no",
    post.resNo,
    post.name,
    post.mail,
    post.date,
    post.id,
    post.message
  ).nonEmpty
}

/**
  * Thread DOのlogs表のリポジトリ
  *
  * @param sql Thread DOのSQLite
  */
final class PosterLogRepository(sql: DurableSql) {
  private val columns = SqlText.columns[PosterLog]()

  /**
    * 投稿者情報を追加します
    *
    * @param log 投稿者情報
    */
  def insert(log: PosterLog): Unit = sql.insert("logs", log)

  /**
    * レスの投稿者情報を取得します
    *
    * @param resNo レス番号
    * @return 投稿者情報
    */
  def find(resNo: Int): Option[PosterLog] = sql.all[PosterLog](s"SELECT $columns FROM logs WHERE res_no = ?1", resNo).headOption

  /**
    * アカウントまたはIPが同じ投稿者情報を取得します
    *
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return レス番号順の投稿者情報
    */
  def findByPoster(accountId: Option[String], ip: Option[String]): Vector[PosterLog] =
    sql.all[PosterLog](s"SELECT $columns FROM logs WHERE account_id = ?1 OR ip = ?2 ORDER BY res_no", accountId, ip)

  /**
    * スレッド内の直近の書き込みを数えます
    *
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 対象にする件数
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return 書き込み数
    */
  def countRecent(since: Long, limit: Int, accountId: Option[String], ip: Option[String]): ThreadPostCount =
    sql.all[ThreadPostCount](
      """SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip
FROM (SELECT account_id, ip FROM logs WHERE created_at > ?1 ORDER BY res_no DESC LIMIT ?2)""",
      since,
      limit,
      accountId,
      ip
    ).headOption.getOrElse(ThreadPostCount(0, 0, 0))

  /**
    * 保存期限が切れた投稿者情報を削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def deleteExpired(now: Long): Unit = sql.execute("DELETE FROM logs WHERE expires_at <= ?1", now)

  /** 最も古いレスの保存期限を取得します。保存期間は一定で、レス番号順に期限が来る前提 */
  def nextExpiry(): Option[Long] = sql.values[Long]("SELECT expires_at FROM logs ORDER BY res_no LIMIT 1").headOption
}

/**
  * Thread DOのmeta表のリポジトリ
  *
  * @param sql Thread DOのSQLite
  */
final class ThreadMetaRepository(sql: DurableSql) {

  /** 付帯情報を取得します。まだ無ければ初期値 */
  def find(): ThreadMeta =
    sql.all[ThreadMeta]("SELECT pv_count, status FROM meta WHERE id = 1").headOption.getOrElse(ThreadMeta(0, ThreadStatus.Active))

  /**
    * PVを加算します
    *
    * @param count 加算する数
    * @return 加算後のPV数
    */
  def addPageViews(count: Int): Int = sql.values[Int](
    "INSERT INTO meta(id, pv_count) VALUES (1, ?1) ON CONFLICT(id) DO UPDATE SET pv_count = pv_count + excluded.pv_count RETURNING pv_count",
    count
  ).headOption.getOrElse(0)

  /**
    * 状態を変更します
    *
    * @param status 状態
    */
  def setStatus(status: ThreadStatus): Unit =
    sql.execute("INSERT INTO meta(id, status) VALUES (1, ?1) ON CONFLICT(id) DO UPDATE SET status = excluded.status", status.code)
}
