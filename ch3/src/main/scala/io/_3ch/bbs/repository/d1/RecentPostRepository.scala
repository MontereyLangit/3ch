package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.{RecentPost, RecentPostCount, RegulationCount, RegulationLog, RegulationRuleCount}
import io._3ch.bbs.repository.sql.{D1Sql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 全板の直近書き込みのリポジトリ
  *
  * @param sql LOGGING D1
  */
final class RecentPostRepository(sql: D1Sql) {

  /**
    * 書き込みを追加します
    *
    * 同じレスが既にあれば追加しない
    *
    * @param post 書き込み
    */
  def insert(post: RecentPost): Future[Unit] =
    sql.insert("recent_posts", post, suffix = "ON CONFLICT(board_id, thread_key, res_no) DO NOTHING").map(_ => ())

  /**
    * 書き込みを新しい順に取得します
    *
    * @param limit 件数
    * @return 書き込み
    */
  def findLatest(limit: Int): Future[Vector[RecentPost]] =
    sql.all[RecentPost](s"SELECT ${SqlText.columns[RecentPost]()} FROM recent_posts ORDER BY created_at DESC LIMIT ?1", limit)

  /**
    * 同じ本文の書き込みの最終時刻を取得します（CoPiPe）
    *
    * 直近3600秒または最新500件に入る、1日以内の書き込みを対象にする
    *
    * @param hash 畳み込んだ本文のMD5
    * @param level 畳み込みレベル
    * @param now 現在時刻（Unixミリ秒）
    * @return 最終時刻（Unixミリ秒）
    */
  def findLastCopy(hash: String, level: Int, now: Long): Future[Option[Long]] = sql.values[Option[Long]](
    """SELECT max(created_at) AS created_at FROM recent_posts
WHERE copipe_hash = ?1 AND copipe_level = ?2 AND created_at > ?3 - 86400000
  AND (created_at > ?3 - 3600000 OR created_at >= coalesce((SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET 499), 0))""",
    hash,
    level,
    now
  ).map(_.headOption.flatten)

  /**
    * 直近の書き込みを数えます（We hate Continuous）
    *
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 対象にする件数（timecount）
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @param copipeHash 畳み込んだ本文のMD5
    * @return 書き込み数
    */
  def countRecent(
      since: Long,
      limit: Int,
      accountId: Option[String],
      ip: Option[String],
      copipeHash: Option[String]
  ): Future[RecentPostCount] = sql.first[RecentPostCount](
    """SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip,
       coalesce(sum(copipe_hash = ?5), 0) AS by_message
FROM (SELECT account_id, ip, copipe_hash FROM recent_posts WHERE created_at > ?1 ORDER BY created_at DESC LIMIT ?2)""",
    since,
    limit,
    accountId,
    ip,
    copipeHash
  ).map(_.getOrElse(RecentPostCount(0, 0, 0, 0)))

  /**
    * 直近3600秒と最新の件数のどちらにも入らない書き込みを削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param keep 時刻によらず残す件数
    * @return 削除した件数
    */
  def deleteOld(now: Long, keep: Int): Future[Int] = sql.execute(
    """DELETE FROM recent_posts WHERE created_at <= ?1 - 3600000
  AND created_at < (SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET ?2 - 1)""",
    now,
    keep
  )

  /**
    * 保存期限が切れた書き込みを削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 削除した件数
    */
  def deleteExpired(now: Long): Future[Int] = sql.execute("DELETE FROM recent_posts WHERE expires_at <= ?1", now)
}

/**
  * 規制ログのリポジトリ
  *
  * @param sql LOGGING D1
  */
final class RegulationLogRepository(sql: D1Sql) {

  /**
    * 規制に掛かった記録を追加します
    *
    * 同じ記録IDが既にあれば追加しない
    *
    * @param log 記録
    */
  def insert(log: RegulationLog): Future[Unit] = sql.insert("regulation_logs", log, suffix = "ON CONFLICT(id) DO NOTHING").map(_ => ())

  /**
    * 記録を新しい順に取得します
    *
    * @param limit 件数
    * @param offset 飛ばす件数
    * @return 記録
    */
  def findLatest(limit: Int, offset: Int): Future[Vector[RegulationLog]] = sql.all[RegulationLog](
    s"SELECT ${SqlText.columns[RegulationLog]()} FROM regulation_logs ORDER BY rowid DESC LIMIT ?1 OFFSET ?2",
    limit,
    offset
  )

  /**
    * 補助規制の別リストの件数を取得します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param asn 自律システム番号
    * @param region 都道府県
    * @param deviceId 端末ID
    * @return 期限内の件数
    */
  def countActive(now: Long, asn: Option[Long], region: Option[String], deviceId: Option[String]): Future[RegulationCount] =
    sql.first[RegulationCount](
      """SELECT coalesce(sum(asn = ?2 AND region = ?3), 0) AS by_isp_range, coalesce(sum(asn = ?2), 0) AS by_asn,
       coalesce(sum(region = ?3), 0) AS by_region, coalesce(sum(devices_id = ?4), 0) AS by_device
FROM regulation_logs WHERE counted_until > ?1""",
      now,
      asn,
      region,
      deviceId
    ).map(_.getOrElse(RegulationCount(0, 0, 0, 0)))

  /**
    * アカウントが規制に掛かった回数を、規制の種類ごとに取得します
    *
    * 記録だけで拒否しなかったものは数えない
    *
    * @param accountId 内部アカウントID
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 規制の種類ごとの件数
    */
  def countByRule(accountId: String, since: Long): Future[Vector[RegulationRuleCount]] = sql.all[RegulationRuleCount](
    "SELECT rule, count(*) AS n FROM regulation_logs WHERE account_id = ?1 AND created_at > ?2 AND is_enforced = 1 GROUP BY rule",
    accountId,
    since
  )

  /**
    * 保存期限が切れた記録を削除します
    *
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 1回に削除する件数
    * @return 削除した件数
    */
  def deleteExpired(now: Long, limit: Int): Future[Int] =
    sql.execute("DELETE FROM regulation_logs WHERE id IN (SELECT id FROM regulation_logs WHERE expires_at <= ?1 LIMIT ?2)", now, limit)
}
