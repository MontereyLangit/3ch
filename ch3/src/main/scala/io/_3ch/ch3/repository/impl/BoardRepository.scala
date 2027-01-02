package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.{Board, BoardMenuEntry, Category}
import io._3ch.ch3.external.cloudflare.{BoardV2DoStub, WorkerEnv}
import io._3ch.ch3.external.sql.SqlText
import EntityRows.given
import io._3ch.ch3.common.model.{BbsSettings, BoardId}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板とカテゴリのリポジトリ
  */
object BoardRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.BBS_DB)

  private def boardStub(env: WorkerEnv, board: BoardId): BoardV2DoStub = env.BOARD_DO.get(env.BOARD_DO.idFromName(board.value))

  /**
    * カテゴリを追加します
    *
    * @param env Workersの実行環境
    * @param name カテゴリ名
    * @param sortOrder BBSMENUでの並び順
    * @return 採番したカテゴリID
    */
  def insertCategory(env: WorkerEnv)(name: String, sortOrder: Int): Future[Option[Int]] =
    sql(env).values[Int]("INSERT INTO categories(name, sort_order) VALUES (?1, ?2) RETURNING id", name, sortOrder).map(_.headOption)

  /**
    * すべてのカテゴリを並び順に取得します
    *
    * @param env Workersの実行環境
    * @return カテゴリ
    */
  def listCategories(env: WorkerEnv)(): Future[Vector[Category]] =
    sql(env).all[Category](s"SELECT ${SqlText.columns[Category]()} FROM categories ORDER BY sort_order, id")

  /**
    * 板を追加します
    *
    * @param env Workersの実行環境
    * @param board 板
    * @return 追加したか（同じ板IDの板があればfalse）
    */
  def insert(env: WorkerEnv)(board: Board): Future[Boolean] =
    sql(env).insert("boards", board, suffix = "ON CONFLICT(board_id) DO NOTHING").map(_ > 0)

  /**
    * 板を取得します
    *
    * @param env Workersの実行環境
    * @param id 板ID
    * @return 板
    */
  def find(env: WorkerEnv)(id: BoardId): Future[Option[Board]] =
    sql(env).first[Board](s"SELECT ${SqlText.columns[Board]()} FROM boards WHERE board_id = ?1", id.value)

  /**
    * 板名、設定、ローカルルールを更新します
    *
    * @param env Workersの実行環境
    * @param id 板ID
    * @param title 板名
    * @param settingTxt 板設定
    * @param headTxt head.txtの本文
    * @param now 現在時刻（Unixミリ秒）
    * @return 更新したか
    */
  def updateSettings(env: WorkerEnv)(id: BoardId, title: String, settingTxt: BbsSettings, headTxt: String, now: Long): Future[Boolean] =
    sql(env).execute(
      "UPDATE boards SET title = ?2, setting_txt = ?3, head_txt = ?4, updated_at = max(?5, updated_at + 1) WHERE board_id = ?1",
      id.value,
      title,
      settingTxt.toString,
      headTxt,
      now
    ).map(_ > 0)

  /**
    * 読み込んだ後に更新されていない場合だけ、板名と設定を更新します
    *
    * 更新時刻は更新のたびに必ず進むので、読み込み時の更新時刻と比べて判定する
    *
    * @param env Workersの実行環境
    * @param loaded 読み込んだ板
    * @param title 板名
    * @param settingTxt 板設定
    * @param now 現在時刻（Unixミリ秒）
    * @return 更新したか
    */
  def replaceSettings(env: WorkerEnv)(loaded: Board, title: String, settingTxt: BbsSettings, now: Long): Future[Boolean] =
    sql(env).execute(
      "UPDATE boards SET title = ?2, setting_txt = ?3, updated_at = max(?4, updated_at + 1) WHERE board_id = ?1 AND updated_at = ?5",
      loaded.boardId.value,
      title,
      settingTxt.toString,
      now,
      loaded.updatedAt
    ).map(_ > 0)

  /**
    * BBSMENUに載せる板を掲載順に取得します
    *
    * カテゴリ内は最終投稿時刻の新しい順、同じ時刻なら板の並び順
    *
    * @param env Workersの実行環境
    * @return BBSMENUに載せる板
    */
  def listMenu(env: WorkerEnv)(): Future[Vector[BoardMenuEntry]] = sql(env).all[BoardMenuEntry](
    """SELECT c.id AS category_id, c.name AS category_name, b.board_id, b.title
FROM categories c JOIN boards b ON b.categories_id = c.id
ORDER BY c.sort_order, c.id, b.last_posted_at DESC, b.sort_order, b.board_id"""
  )

  /**
    * 板の最終投稿時刻を進めます
    *
    * 板のDOが保持している時刻より新しい場合だけBBS D1を更新するので、更新は1秒に1回までになる
    * 記録済みの時刻より古い時刻には戻さない
    *
    * @param env Workersの実行環境
    * @param id 板ID
    * @param postedAt 投稿時刻（Unixミリ秒）
    */
  def updateLastPosted(env: WorkerEnv)(id: BoardId, postedAt: Long): Future[Unit] =
    boardStub(env, id).advanceLastPosted((postedAt / 1000).toDouble).toFuture.flatMap { advanced =>
      if (advanced)
        sql(env).execute("UPDATE boards SET last_posted_at = ?2 WHERE board_id = ?1 AND last_posted_at < ?2", id.value, postedAt).map(_ =>
          ()
        )
      else Future.unit
    }
}
