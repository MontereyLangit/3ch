package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.{Board, BoardMenuEntry, Category, Thread, ThreadCreationCount, ThreadSettings, ThreadStatus}
import io._3ch.bbs.repository.sql.{D1Sql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板とカテゴリのリポジトリ
  *
  * @param sql BBS D1
  */
final class BoardCatalogRepository(sql: D1Sql) {

  /**
    * カテゴリを追加します
    *
    * @param name カテゴリ名
    * @param sortOrder BBSMENUでの並び順
    * @return 採番したカテゴリID
    */
  def insertCategory(name: String, sortOrder: Int): Future[Option[Int]] =
    sql.values[Int]("INSERT INTO categories(name, sort_order) VALUES (?1, ?2) RETURNING id", name, sortOrder).map(_.headOption)

  /** すべてのカテゴリを並び順に取得します */
  def findCategories(): Future[Vector[Category]] =
    sql.all[Category](s"SELECT ${SqlText.columns[Category]()} FROM categories ORDER BY sort_order, id")

  /**
    * 板を追加します
    *
    * @param board 板
    */
  def insert(board: Board): Future[Unit] = sql.insert("boards", board).map(_ => ())

  /**
    * 板を取得します
    *
    * @param id 板ID
    * @return 板
    */
  def find(id: BoardId): Future[Option[Board]] =
    sql.first[Board](s"SELECT ${SqlText.columns[Board]()} FROM boards WHERE board_id = ?1", id.value)

  /**
    * 板名、設定、ローカルルールを更新します
    *
    * @param id 板ID
    * @param title 板名
    * @param settingTxt SETTING.TXTの本文
    * @param headTxt head.txtの本文
    * @param now 現在時刻（Unixミリ秒）
    * @return 更新したか
    */
  def updateSettings(id: BoardId, title: String, settingTxt: String, headTxt: String, now: Long): Future[Boolean] = sql.execute(
    "UPDATE boards SET title = ?2, setting_txt = ?3, head_txt = ?4, updated_at = ?5 WHERE board_id = ?1",
    id.value,
    title,
    settingTxt,
    headTxt,
    now
  ).map(_ > 0)

  /** BBSMENUに載せる板を掲載順に取得します */
  def findMenu(): Future[Vector[BoardMenuEntry]] = sql.all[BoardMenuEntry](
    """SELECT c.id AS category_id, c.name AS category_name, b.board_id, b.title
FROM categories c JOIN boards b ON b.categories_id = c.id
ORDER BY c.sort_order, c.id, b.sort_order, b.board_id"""
  )
}

/**
  * スレッド一覧のリポジトリ
  *
  * @param sql BBS D1
  */
final class ThreadCatalogRepository(sql: D1Sql) {
  private val columns = SqlText.columns[Thread]()

  /**
    * スレッドを追加します
    *
    * @param thread スレッド
    * @param settingTxt 設定コマンドによるスレッド設定
    * @return 追加したか（同じキーのスレッドがあればfalse）
    */
  def insert(thread: Thread, settingTxt: String): Future[Boolean] = sql.insert(
    "threads",
    thread,
    extra = Seq("setting_txt" -> settingTxt),
    suffix = "ON CONFLICT(board_id, thread_key) DO NOTHING"
  ).map(_ > 0)

  /**
    * スレッドを取得します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return スレッド
    */
  def find(board: BoardId, key: ThreadKey): Future[Option[Thread]] =
    sql.first[Thread](s"SELECT $columns FROM threads WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value)

  /**
    * 書き込みを一覧に反映します
    *
    * 遅れて届いた古い内容は反映しない
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param resnum レス数
    * @param pv PV数
    * @param ccu 同時接続数
    * @param postedAt 書き込み時刻（Unixミリ秒）
    * @return 反映したか
    */
  def updatePosted(board: BoardId, key: ThreadKey, resnum: Int, pv: Int, ccu: Int, postedAt: Long): Future[Boolean] = sql.execute(
    "UPDATE threads SET resnum = ?3, pv = ?4, ccu = ?5, last_posted_at = ?6 WHERE board_id = ?1 AND thread_key = ?2 AND resnum < ?3",
    board.value,
    key.value,
    resnum,
    pv,
    ccu,
    postedAt
  ).map(_ > 0)

  /**
    * スレッド設定を更新します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param settingTxt 設定コマンドによるスレッド設定
    * @return 更新したか
    */
  def updateSettings(board: BoardId, key: ThreadKey, settingTxt: String): Future[Boolean] =
    sql.execute("UPDATE threads SET setting_txt = ?3 WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value, settingTxt).map(_ >
      0)

  /**
    * スレッドの状態を更新します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param status 状態
    * @return 更新したか
    */
  def updateStatus(board: BoardId, key: ThreadKey, status: ThreadStatus): Future[Boolean] =
    sql.execute("UPDATE threads SET status = ?3 WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value, status.code).map(_ > 0)

  /**
    * 板設定とスレッド設定を取得します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return 板設定とスレッド設定
    */
  def findSettings(board: BoardId, key: ThreadKey): Future[Option[ThreadSettings]] = sql.first[ThreadSettings](
    """SELECT b.setting_txt AS board_setting_txt, t.setting_txt AS thread_setting_txt, t.subject, t.status
FROM threads t JOIN boards b ON b.board_id = t.board_id WHERE t.board_id = ?1 AND t.thread_key = ?2""",
    board.value,
    key.value
  )

  /**
    * 板のスレッドを更新の新しい順に取得します
    *
    * @param board 板ID
    * @param limit 件数
    * @return 削除済みを除くスレッド
    */
  def findByBoard(board: BoardId, limit: Int): Future[Vector[Thread]] = sql.all[Thread](
    s"SELECT $columns FROM threads WHERE board_id = ?1 AND status <> 'deleted' ORDER BY last_posted_at DESC LIMIT ?2",
    board.value,
    limit
  )

  /**
    * 全板のスレッドを更新の新しい順に取得します
    *
    * @param before この時刻より前に更新されたスレッドを対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 削除済みを除くスレッド
    */
  def findRecent(before: Long, limit: Int): Future[Vector[Thread]] = sql.all[Thread](
    s"SELECT $columns FROM threads WHERE status <> 'deleted' AND last_posted_at < ?1 ORDER BY last_posted_at DESC LIMIT ?2",
    before,
    limit
  )

  /**
    * 全板のスレッドを勢いの強い順に取得します
    *
    * 勢いは1日あたりのレス数とし、同じならPV数の多い順
    *
    * @param since この時刻より後に更新されたスレッドを対象にする（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 件数
    * @return 削除済みを除くスレッド
    */
  def findTrending(since: Long, now: Long, limit: Int): Future[Vector[Thread]] = sql.all[Thread](
    s"""SELECT $columns FROM threads WHERE status <> 'deleted' AND last_posted_at > ?1
ORDER BY resnum * 86400.0 / max(?2 / 1000 - thread_key, 1) DESC, pv DESC LIMIT ?3""",
    since,
    now,
    limit
  )

  /**
    * カテゴリ内の板のスレッドを更新の新しい順に取得します
    *
    * @param categoryId カテゴリID
    * @param before この時刻より前に更新されたスレッドを対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 削除済みを除くスレッド
    */
  def findByCategory(categoryId: Int, before: Long, limit: Int): Future[Vector[Thread]] = sql.all[Thread](
    s"""SELECT ${SqlText.columns[Thread]("t")} FROM threads t JOIN boards b ON b.board_id = t.board_id
WHERE b.categories_id = ?1 AND t.status <> 'deleted' AND t.last_posted_at < ?2 ORDER BY t.last_posted_at DESC LIMIT ?3""",
    categoryId,
    before,
    limit
  )

  /**
    * スレッドタイトルに語句を含むスレッドを、更新の新しい順に取得します
    *
    * 全スレッドを読む。`+` は、表との往復で遅くなる更新順のインデックスを使わせないための指定
    *
    * @param text 語句
    * @param before この時刻より前に更新されたスレッドを対象にする（Unixミリ秒）
    * @param limit 件数
    * @return 削除済みを除くスレッド
    */
  def search(text: String, before: Long, limit: Int): Future[Vector[Thread]] = sql.all[Thread](
    s"""SELECT $columns FROM threads WHERE instr(subject, ?1) > 0 AND status <> 'deleted' AND +last_posted_at < ?2
ORDER BY +last_posted_at DESC LIMIT ?3""",
    text,
    before,
    limit
  )

  /**
    * 同じスレッドタイトルのスレッドが直近に立ったかを調べます
    *
    * @param board 板ID
    * @param subject スレッドタイトル
    * @param since このスレッドキーより後を対象にする
    * @return 同じタイトルのスレッドがあるか
    */
  def existsSubject(board: BoardId, subject: String, since: ThreadKey): Future[Boolean] = sql.values[ThreadKey](
    "SELECT thread_key FROM threads WHERE board_id = ?1 AND thread_key > ?2 AND subject = ?3 LIMIT 1",
    board.value,
    since.value,
    subject
  ).map(_.nonEmpty)

  /**
    * 板で最後に立ったスレッドのキーを取得します
    *
    * @param board 板ID
    * @return スレッドキー
    */
  def findLatestKey(board: BoardId): Future[Option[ThreadKey]] =
    sql.values[Option[ThreadKey]]("SELECT max(thread_key) AS thread_key FROM threads WHERE board_id = ?1", board.value)
      .map(_.headOption.flatten)

  /**
    * 直近のスレ立てを数えます
    *
    * @param board 板ID
    * @param since このスレッドキーより後を対象にする
    * @param createrId 作成者ID
    * @return スレ立て数
    */
  def countCreated(board: BoardId, since: ThreadKey, createrId: Option[String]): Future[ThreadCreationCount] =
    sql.first[ThreadCreationCount](
      "SELECT count(*) AS total, coalesce(sum(creater_id = ?3), 0) AS own FROM threads WHERE board_id = ?1 AND thread_key > ?2",
      board.value,
      since.value,
      createrId
    ).map(_.getOrElse(ThreadCreationCount(0, 0)))
}
