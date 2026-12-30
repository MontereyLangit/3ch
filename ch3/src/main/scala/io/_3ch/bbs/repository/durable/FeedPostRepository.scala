package io._3ch.bbs.repository.durable

import io._3ch.bbs.domain.entity.{FeedPost, NewPost, ThreadTatesugi, ThreadTatesugiMatch}
import io._3ch.bbs.repository.sql.{DurableSql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.{BoardId, ThreadKey}

/**
  * Board DOのrecent_feed_posts表のリポジトリ
  *
  * @param sql Board DOのSQLite
  */
final class FeedPostRepository(sql: DurableSql) {

  /**
    * レスを追加します
    *
    * 同じレスがあれば上書きする
    *
    * @param post レス
    */
  def upsert(post: FeedPost): Unit = sql.insert(
    "recent_feed_posts",
    post,
    suffix =
      """ON CONFLICT(board_id, thread_key, res_no) DO UPDATE SET name = excluded.name, mail = excluded.mail, date = excluded.date,
  id = excluded.id, message = excluded.message, subject = excluded.subject, pv = excluded.pv, ccu = excluded.ccu, created_at = excluded.created_at"""
  )

  /**
    * スレッド内の古いレスを削除します
    *
    * >>1は残す
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param lastResNo 最新のレス番号
    * @param keep 残す最新レスの数
    */
  def trimPosts(board: BoardId, key: ThreadKey, lastResNo: Int, keep: Int): Unit = sql.execute(
    "DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2 AND res_no > 1 AND res_no <= ?3 - ?4",
    board.value,
    key.value,
    lastResNo,
    keep
  )

  /**
    * 更新の古いスレッドを削除します
    *
    * @param keep 残すスレッドの数
    */
  def trimThreads(keep: Int): Unit = sql.execute(
    """DELETE FROM recent_feed_posts WHERE (board_id, thread_key) IN (
  SELECT board_id, thread_key FROM recent_feed_posts GROUP BY board_id, thread_key ORDER BY max(created_at) DESC LIMIT -1 OFFSET ?1
)""",
    keep
  )

  /**
    * >>1に載せるPV数と同時接続数を更新します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param pv PV数
    * @param ccu 同時接続数
    */
  def updateCounts(board: BoardId, key: ThreadKey, pv: Int, ccu: Int): Unit = sql.execute(
    "UPDATE recent_feed_posts SET pv = ?3, ccu = ?4 WHERE board_id = ?1 AND thread_key = ?2 AND res_no = 1",
    board.value,
    key.value,
    pv,
    ccu
  )

  /**
    * スレッドフィードを取得します
    *
    * スレッドは更新の新しい順、スレッド内はレス番号順
    *
    * @param limit スレッドの数
    * @param offset 飛ばすスレッドの数
    * @return レス
    */
  def findThreads(limit: Int, offset: Int): Vector[FeedPost] = sql.all[FeedPost](
    s"""SELECT ${SqlText.columns[FeedPost]("p")} FROM (
  SELECT board_id, thread_key, max(created_at) AS last_posted_at FROM recent_feed_posts
  GROUP BY board_id, thread_key ORDER BY last_posted_at DESC LIMIT ?1 OFFSET ?2
) t JOIN recent_feed_posts p ON p.board_id = t.board_id AND p.thread_key = t.thread_key
ORDER BY t.last_posted_at DESC, p.board_id, p.thread_key, p.res_no""",
    limit,
    offset
  )

  /**
    * 新着レスを新しい順に取得します
    *
    * @param limit 件数
    * @return 新着レス
    */
  def findNewPosts(limit: Int): Vector[NewPost] = sql.all[NewPost](
    """SELECT p.board_id, p.thread_key, h.subject AS thread_subject, p.res_no, p.name, p.mail, p.date, p.id, p.message, p.created_at
FROM recent_feed_posts p
JOIN recent_feed_posts h ON h.board_id = p.board_id AND h.thread_key = p.thread_key AND h.res_no = 1
ORDER BY p.created_at DESC LIMIT ?1""",
    limit
  )

  /**
    * スレッドを削除します
    *
    * @param board 板ID
    * @param key スレッドキー
    */
  def deleteThread(board: BoardId, key: ThreadKey): Unit =
    sql.execute("DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value)
}

/**
  * Board DOのthread_tatesugi_count表のリポジトリ
  *
  * @param sql Board DOのSQLite
  */
final class ThreadTatesugiRepository(sql: DurableSql) {

  /**
    * スレ立ての履歴を追加し、古い履歴を削除します
    *
    * @param entry 履歴
    * @param keep 残す件数
    */
  def add(entry: ThreadTatesugi, keep: Int): Unit = {
    sql.insert("thread_tatesugi_count", entry)
    sql.execute(
      "DELETE FROM thread_tatesugi_count WHERE id <= (SELECT id FROM thread_tatesugi_count ORDER BY id DESC LIMIT 1 OFFSET ?1)",
      keep
    )
  }

  /**
    * 直近の履歴に同じグループの記録があるかを調べます
    *
    * 不明（None）の項目はどの記録とも一致しない
    *
    * @param count 直近の件数（BBS_THREAD_TATESUGIの設定値）
    * @param asn 自律システム番号
    * @param region 都道府県
    * @param device 端末情報
    * @return 一致した項目
    */
  def findMatch(count: Int, asn: Option[Long], region: Option[String], device: Option[String]): ThreadTatesugiMatch =
    sql.all[ThreadTatesugiMatch](
      """SELECT coalesce(max(asn = ?2 AND region = ?3), 0) AS by_isp_range, coalesce(max(asn = ?2), 0) AS by_asn,
       coalesce(max(region = ?3), 0) AS by_region, coalesce(max(device = ?4), 0) AS by_device
FROM (SELECT asn, region, device FROM thread_tatesugi_count ORDER BY id DESC LIMIT ?1)""",
      count,
      asn,
      region,
      device
    ).headOption.getOrElse(ThreadTatesugiMatch(byIspRange = false, byAsn = false, byRegion = false, byDevice = false))
}
