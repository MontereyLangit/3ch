package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.sql.SqlText
import io._3ch.ch3.model.entity.FederatedObject
import EntityRows.given
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * レスとActivityPubの投稿の対応のリポジトリ
  */
object FederatedObjectRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.ACTIVITYPUB_DB)

  private val columns = SqlText.columns[FederatedObject]()

  /**
    * 対応を追加します
    *
    * 同じObject IDの対応があれば何もしない
    *
    * @param env Workersの実行環境
    * @param stored 対応
    */
  def insert(env: WorkerEnv)(stored: FederatedObject): Future[Unit] =
    sql(env).insert("objects", stored, suffix = "ON CONFLICT(id) DO NOTHING").map(_ => ())

  /**
    * 書き込む前に、投稿の書き込み権を確保します
    *
    * 書き込みが途中で止まったままの確保は奪う
    * 途中まで書き込んだ投稿を同じスレッドで見つけられるように、最初に確保した書き込み先を引き継ぐ
    *
    * @param env Workersの実行環境
    * @param stored レス番号の無い対応
    * @param staleBefore これより前の確保は途中で止まったとみなす（Unixミリ秒）
    * @return 確保した対応（書き込み済みか、他で書き込み中ならNone）
    */
  def claim(env: WorkerEnv)(stored: FederatedObject, staleBefore: Long): Future[Option[FederatedObject]] = {
    val (query, params) = SqlText.insert(
      "objects",
      stored,
      Nil,
      s"""ON CONFLICT(id) DO UPDATE SET created_at = excluded.created_at
WHERE objects.res_no IS NULL AND objects.created_at < $staleBefore RETURNING $columns"""
    )
    sql(env).first[FederatedObject](query, params*)
  }

  /**
    * 確保した投稿に、書き込んだレスを記録します
    *
    * @param env Workersの実行環境
    * @param id Object ID
    * @param key スレッドキー
    * @param resNo レス番号
    */
  def complete(env: WorkerEnv)(id: String, key: ThreadKey, resNo: Int): Future[Unit] =
    sql(env).execute("UPDATE objects SET thread_key = ?2, res_no = ?3 WHERE id = ?1 AND res_no IS NULL", id, key.value, resNo).map(_ => ())

  /**
    * 書き込まなかった投稿の書き込み権を解放します
    *
    * @param env Workersの実行環境
    * @param id Object ID
    */
  def release(env: WorkerEnv)(id: String): Future[Unit] =
    sql(env).execute("DELETE FROM objects WHERE id = ?1 AND res_no IS NULL", id).map(_ => ())

  /**
    * 書き込めたか分からない投稿を、書き込み先を残したまま、すぐに確保し直せるようにします
    *
    * @param env Workersの実行環境
    * @param id Object ID
    */
  def suspend(env: WorkerEnv)(id: String): Future[Unit] =
    sql(env).execute("UPDATE objects SET created_at = 0 WHERE id = ?1 AND res_no IS NULL", id).map(_ => ())

  /**
    * Object IDから対応を取得します
    *
    * @param env Workersの実行環境
    * @param id Object ID
    * @return 対応
    */
  def find(env: WorkerEnv)(id: String): Future[Option[FederatedObject]] =
    sql(env).first[FederatedObject](s"SELECT $columns FROM objects WHERE id = ?1", id)

  /**
    * レスから対応を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param resNo レス番号
    * @return 対応
    */
  def findByPost(env: WorkerEnv)(board: BoardId, key: ThreadKey, resNo: Int): Future[Option[FederatedObject]] =
    sql(env).first[FederatedObject](
      s"SELECT $columns FROM objects WHERE board_id = ?1 AND thread_key = ?2 AND res_no = ?3",
      board.value,
      key.value,
      resNo
    )

  /**
    * Actorの直近の投稿を数えます
    *
    * @param env Workersの実行環境
    * @param actorId Actor URI
    * @param since この時刻以降を対象にする（Unixミリ秒）
    * @param threadsOnly スレ立てだけを数えるか
    * @return 件数
    */
  def countByActor(env: WorkerEnv)(actorId: String, since: Long, threadsOnly: Boolean): Future[Int] = sql(env).values[Int](
    "SELECT count(*) AS n FROM objects WHERE actors_id = ?1 AND created_at >= ?2" + (if (threadsOnly) " AND res_no = 1" else ""),
    actorId,
    since
  ).map(_.headOption.getOrElse(0))

  /**
    * 板の、このサイトの投稿で始まったスレッドを新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param limit 件数
    * @return >>1の対応
    */
  def listThreads(env: WorkerEnv)(board: BoardId, limit: Int): Future[Vector[FederatedObject]] = sql(env).all[FederatedObject](
    s"""SELECT ${SqlText.columns[FederatedObject]("o")} FROM objects o JOIN actors a ON a.id = o.actors_id
WHERE o.board_id = ?1 AND o.res_no = 1 AND o.deleted_at IS NULL AND a.type <> 'external' ORDER BY o.created_at DESC LIMIT ?2""",
    board.value,
    limit
  )

  /**
    * 板の、このサイトの投稿で始まったスレッドを数えます
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @return 件数
    */
  def countThreads(env: WorkerEnv)(board: BoardId): Future[Int] = sql(env).values[Int](
    """SELECT count(*) AS n FROM objects o JOIN actors a ON a.id = o.actors_id
WHERE o.board_id = ?1 AND o.res_no = 1 AND o.deleted_at IS NULL AND a.type <> 'external'""",
    board.value
  ).map(_.headOption.getOrElse(0))

  /**
    * Actorの投稿を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param actorId Actor URI
    * @param limit 件数
    * @return 対応
    */
  def listByActor(env: WorkerEnv)(actorId: String, limit: Int): Future[Vector[FederatedObject]] = sql(env).all[FederatedObject](
    s"SELECT $columns FROM objects WHERE actors_id = ?1 AND deleted_at IS NULL ORDER BY created_at DESC LIMIT ?2",
    actorId,
    limit
  )

  /**
    * Actorの投稿を数えます
    *
    * @param env Workersの実行環境
    * @param actorId Actor URI
    * @return 件数
    */
  def countObjects(env: WorkerEnv)(actorId: String): Future[Int] =
    sql(env).values[Int]("SELECT count(*) AS n FROM objects WHERE actors_id = ?1 AND deleted_at IS NULL", actorId)
      .map(_.headOption.getOrElse(0))

  /**
    * 投稿を削除済みにします
    *
    * @param env Workersの実行環境
    * @param id Object ID
    * @param now 削除時刻（Unixミリ秒）
    * @return 削除済みにしたか
    */
  def updateDeleted(env: WorkerEnv)(id: String, now: Long): Future[Boolean] =
    sql(env).execute("UPDATE objects SET deleted_at = ?2 WHERE id = ?1 AND deleted_at IS NULL", id, now).map(_ > 0)

  /**
    * スレッドの投稿をすべて削除済みにします
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param now 削除時刻（Unixミリ秒）
    */
  def updateThreadDeleted(env: WorkerEnv)(board: BoardId, key: ThreadKey, now: Long): Future[Unit] = sql(env).execute(
    "UPDATE objects SET deleted_at = ?3 WHERE board_id = ?1 AND thread_key = ?2 AND deleted_at IS NULL",
    board.value,
    key.value,
    now
  ).map(_ => ())

  /**
    * スレッドの移動を対応に反映します
    *
    * Object IDは変えない
    *
    * @param env Workersの実行環境
    * @param source 移動元の板IDとスレッドキー
    * @param target 移動先の板IDとスレッドキー
    */
  def updateThreadPlace(env: WorkerEnv)(source: (BoardId, ThreadKey), target: (BoardId, ThreadKey)): Future[Unit] = sql(env).execute(
    "UPDATE objects SET board_id = ?3, thread_key = ?4 WHERE board_id = ?1 AND thread_key = ?2",
    source._1.value,
    source._2.value,
    target._1.value,
    target._2.value
  ).map(_ => ())
}
