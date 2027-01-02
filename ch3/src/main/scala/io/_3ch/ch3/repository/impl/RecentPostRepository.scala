package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.{PostReservation, RecentPost, RecentPostCount, RecentPoster, RegulationRecord}
import io._3ch.ch3.external.cloudflare.{BoardV2DoStub, WorkerEnv}
import io._3ch.ch3.external.sql.{SqlRow, SqlText}
import EntityRows.given
import io._3ch.ch3.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 全板の直近書き込みのリポジトリ
  */
object RecentPostRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.LOGGING_DB)

  /**
    * 板に投稿枠を確保します
    *
    * 直近書込を読む前に確保し、記録か拒否の後に解放すること
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param poster 投稿者
    * @return 投稿枠
    */
  def reserve(env: WorkerEnv)(board: BoardId, poster: RecentPoster): Future[PostReservation] =
    boardStub(env, board).reservePost(SqlRow[RecentPoster].encode(poster)).toFuture
      .map(reserved => PostReservation(reserved.id.toLong, reserved.earlier.toVector.map(SqlRow[RecentPoster].decode)))

  /**
    * 投稿枠を解放します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param reservation 投稿枠
    */
  def release(env: WorkerEnv)(board: BoardId, reservation: PostReservation): Future[Unit] =
    boardStub(env, board).releasePost(reservation.id.toDouble).toFuture

  /**
    * 書き込みを追加します
    *
    * 同じレスが既にあれば追加しない
    *
    * @param env Workersの実行環境
    * @param post 書き込み
    */
  def insert(env: WorkerEnv)(post: RecentPost): Future[Unit] =
    sql(env).insert("recent_posts", post, suffix = "ON CONFLICT(board_id, thread_key, res_no) DO NOTHING").map(_ => ())

  /**
    * 書き込みを新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param limit 件数
    * @return 書き込み
    */
  def listLatest(env: WorkerEnv)(limit: Int): Future[Vector[RecentPost]] =
    sql(env).all[RecentPost](s"SELECT ${SqlText.columns[RecentPost]()} FROM recent_posts ORDER BY created_at DESC LIMIT ?1", limit)

  /**
    * 全板の直近の書き込みの投稿者を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param since この時刻以降を対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 投稿者
    */
  def listPosters(env: WorkerEnv)(since: Long, limit: Int): Future[Vector[RecentPoster]] = sql(env).all[RecentPoster](
    s"SELECT ${SqlText.columns[RecentPoster]()} FROM recent_posts WHERE created_at >= ?1 ORDER BY created_at DESC LIMIT ?2",
    since,
    limit
  )

  /**
    * 板のSMB48の別リストに記録を追加します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param record 通常規制に掛かった投稿者のグループの記録
    * @param expired この時刻以前の記録を削除する（Unixミリ秒）
    */
  def addRateRecord(env: WorkerEnv)(board: BoardId, record: RegulationRecord, expired: Long): Future[Unit] =
    boardStub(env, board).addPostRateRecord(SqlRow[RegulationRecord].encode(record), expired.toDouble).toFuture

  /**
    * 板のSMB48の別リストの記録を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 記録
    */
  def listRateRecords(env: WorkerEnv)(board: BoardId, since: Long): Future[Vector[RegulationRecord]] =
    boardStub(env, board).listPostRateRecords(since.toDouble).toFuture.map(_.toVector.map(SqlRow[RegulationRecord].decode))

  /**
    * 板の直近のスレ立ての投稿者を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param since この時刻以降を対象にする（Unixミリ秒）
    * @param limit 件数
    * @return >>1の投稿者
    */
  def listThreadCreators(env: WorkerEnv)(board: BoardId, since: Long, limit: Int): Future[Vector[RecentPoster]] =
    sql(env).all[RecentPoster](
      s"""SELECT ${SqlText.columns[RecentPoster]()} FROM recent_posts
WHERE board_id = ?1 AND created_at >= ?2 AND res_no = 1 ORDER BY created_at DESC LIMIT ?3""",
      board.value,
      since,
      limit
    )

  /**
    * 同じ本文の書き込みの最終時刻を取得します（CoPiPe）
    *
    * 直近3600秒または最新500件に入る、1日以内の書き込みを対象にする
    *
    * @param env Workersの実行環境
    * @param hash 畳み込んだ本文のMD5
    * @param level 畳み込みレベル
    * @param now 現在時刻（Unixミリ秒）
    * @return 最終時刻（Unixミリ秒）
    */
  def findLastCopy(env: WorkerEnv)(hash: String, level: Int, now: Long): Future[Option[Long]] = sql(env).values[Option[Long]](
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
    * @param env Workersの実行環境
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 対象にする件数（timecount）
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @param copipeHash 畳み込んだ本文のMD5
    * @return 書き込み数
    */
  def countRecent(env: WorkerEnv)(
      since: Long,
      limit: Int,
      accountId: Option[String],
      ip: Option[String],
      copipeHash: Option[String]
  ): Future[RecentPostCount] = sql(env).first[RecentPostCount](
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
    * @param env Workersの実行環境
    * @param now 現在時刻（Unixミリ秒）
    * @param keep 時刻によらず残す件数
    * @return 削除した件数
    */
  def deleteOld(env: WorkerEnv)(now: Long, keep: Int): Future[Int] = sql(env).execute(
    """DELETE FROM recent_posts WHERE created_at <= ?1 - 3600000
  AND created_at < (SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET ?2 - 1)""",
    now,
    keep
  )

  /**
    * 保存期限が切れた書き込みを削除します
    *
    * @param env Workersの実行環境
    * @param now 現在時刻（Unixミリ秒）
    * @return 削除した件数
    */
  def deleteExpired(env: WorkerEnv)(now: Long): Future[Int] = sql(env).execute("DELETE FROM recent_posts WHERE expires_at <= ?1", now)

  private def boardStub(env: WorkerEnv, board: BoardId): BoardV2DoStub = env.BOARD_DO.get(env.BOARD_DO.idFromName(board.value))
}
