package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.{RegulationRecord, Thread, ThreadCreationCount, ThreadCursor, ThreadList, ThreadSettings, ThreadStatus}
import io._3ch.ch3.external.cloudflare.{BoardV2DoStub, WorkerEnv}
import io._3ch.ch3.external.sql.{SqlParam, SqlRow, SqlText}
import EntityRows.given
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * スレッドの一覧情報とスレ立て履歴のリポジトリ
  *
  * 一覧情報はBBS D1に、板のスレッド一覧のキャッシュとスレ立て履歴はBoard DOに持つ
  */
object ThreadRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.BBS_DB)

  /** threads表から読む列 */
  private val columns = SqlText.columns[Thread]()

  /** 板のスレッド一覧に載せるスレッドの数 */
  private val listLimit = 1000

  /** どの最終書き込み時刻よりも後の時刻（JavaScriptの安全な整数の上限） */
  private val latestTime = 9007199254740991L

  /**
    * スレッドを追加します
    *
    * @param env Workersの実行環境
    * @param thread スレッド
    * @param settingTxt 設定コマンドによるスレッド設定
    * @return 追加したか（同じキーのスレッドがあればfalse）
    */
  def insert(env: WorkerEnv)(thread: Thread, settingTxt: BbsSettings): Future[Boolean] = sql(env).insert(
    "threads",
    thread,
    extra = Seq("setting_txt" -> settingTxt.toString),
    suffix = "ON CONFLICT(board_id, thread_key) DO NOTHING"
  ).map(_ > 0)

  /**
    * スレッド設定が投稿時に読んだ内容のままなら、置き換えます
    *
    * 削除済みのスレッドは変更しない
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param previous 投稿時に読んだスレッド設定
    * @param next 置き換え後のスレッド設定
    * @return 置き換えたか
    */
  def compareSettings(env: WorkerEnv)(board: BoardId, key: ThreadKey, previous: BbsSettings, next: BbsSettings): Future[Boolean] =
    sql(env).execute(
      """UPDATE threads SET setting_txt = ?4 WHERE board_id = ?1 AND thread_key = ?2 AND status <> 'deleted'
        AND (setting_txt = ?3 OR (setting_txt = '' AND ?3 = char(10)))""",
      board.value,
      key.value,
      previous.toString,
      next.toString
    ).map(_ > 0)

  /**
    * スレッドを取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @return スレッド
    */
  def find(env: WorkerEnv)(board: BoardId, key: ThreadKey): Future[Option[Thread]] =
    sql(env).first[Thread](s"SELECT $columns FROM threads WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value)

  /**
    * 書き込みを一覧に反映します
    *
    * 遅れて届いた古い内容は反映せず、最終書き込み時刻も戻さない
    * sageの書き込みでは、postedAt に元の最終書き込み時刻を渡す
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param resnum レス数
    * @param pv PV数
    * @param ccu 同時接続数
    * @param postedAt 書き込み時刻（Unixミリ秒）
    * @return 反映したか
    */
  def updatePosted(env: WorkerEnv)(board: BoardId, key: ThreadKey, resnum: Int, pv: Int, ccu: Int, postedAt: Long): Future[Boolean] =
    sql(env).execute(
      "UPDATE threads SET resnum = ?3, pv = ?4, ccu = ?5, last_posted_at = max(last_posted_at, ?6) WHERE board_id = ?1 AND thread_key = ?2 AND resnum < ?3",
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
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param settingTxt 設定コマンドによるスレッド設定
    * @return 更新したか
    */
  def updateSettings(env: WorkerEnv)(board: BoardId, key: ThreadKey, settingTxt: BbsSettings): Future[Boolean] =
    sql(env).execute(
      "UPDATE threads SET setting_txt = ?3 WHERE board_id = ?1 AND thread_key = ?2",
      board.value,
      key.value,
      settingTxt.toString
    ).map(_ >
      0)

  /**
    * スレッドの状態を更新します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param status 状態
    * @return 更新したか
    */
  def updateStatus(env: WorkerEnv)(board: BoardId, key: ThreadKey, status: ThreadStatus): Future[Boolean] =
    sql(env).execute("UPDATE threads SET status = ?3 WHERE board_id = ?1 AND thread_key = ?2", board.value, key.value, status.code).map(_ >
      0)

  /**
    * 板設定とスレッド設定を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @return 板設定とスレッド設定
    */
  def findSettings(env: WorkerEnv)(board: BoardId, key: ThreadKey): Future[Option[ThreadSettings]] = sql(env).first[ThreadSettings](
    """SELECT b.setting_txt AS board_setting_txt, t.setting_txt AS thread_setting_txt, t.subject, t.status
FROM threads t JOIN boards b ON b.board_id = t.board_id WHERE t.board_id = ?1 AND t.thread_key = ?2""",
    board.value,
    key.value
  )

  /**
    * 板のスレッドを更新の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param limit 件数
    * @return 停止中と削除済みを除くスレッド
    */
  def listByBoard(env: WorkerEnv)(board: BoardId, limit: Int): Future[Vector[Thread]] = sql(env).all[Thread](
    s"SELECT $columns FROM threads WHERE board_id = ?1 AND status = 'active' ORDER BY last_posted_at DESC LIMIT ?2",
    board.value,
    limit
  )

  /**
    * 板のスレッドのうち、指定した状態のもののキーを取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param status 状態
    * @return 小さい順のスレッドキー
    */
  def listKeys(env: WorkerEnv)(board: BoardId, status: ThreadStatus): Future[Vector[ThreadKey]] = sql(env).values[ThreadKey](
    "SELECT thread_key FROM threads WHERE board_id = ?1 AND status = ?2 ORDER BY thread_key",
    board.value,
    status.code
  )

  /**
    * 全板のスレッドを更新の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param after 前のページの最後のスレッドの位置（最初のページはNone）
    * @param limit 件数
    * @return 停止中と削除済みを除くスレッド
    */
  def listRecent(env: WorkerEnv)(after: Option[ThreadCursor], limit: Int): Future[Vector[Thread]] = sql(env).all[Thread](
    s"""SELECT $columns FROM threads WHERE status = 'active' AND (last_posted_at, board_id, thread_key) < (?1, ?2, ?3)
ORDER BY last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?4""",
    (cursorParams(after) :+ limit)*
  )

  /**
    * 全板のスレッドを勢いの強い順に取得します
    *
    * 勢いは1日あたりのレス数とし、同じならPV数の多い順
    *
    * @param env Workersの実行環境
    * @param since この時刻より後に更新されたスレッドを対象にする（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 件数
    * @return 停止中と削除済みを除くスレッド
    */
  def listTrending(env: WorkerEnv)(since: Long, now: Long, limit: Int): Future[Vector[Thread]] = sql(env).all[Thread](
    s"""SELECT $columns FROM threads WHERE status = 'active' AND last_posted_at > ?1
ORDER BY resnum * 86400.0 / max(?2 / 1000 - thread_key, 1) DESC, pv DESC LIMIT ?3""",
    since,
    now,
    limit
  )

  /**
    * カテゴリ内の板のスレッドを更新の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param categoryId カテゴリID
    * @param after 前のページの最後のスレッドの位置（最初のページはNone）
    * @param limit 件数
    * @return 停止中と削除済みを除くスレッド
    */
  def listByCategory(env: WorkerEnv)(categoryId: Int, after: Option[ThreadCursor], limit: Int): Future[Vector[Thread]] =
    sql(env).all[Thread](
      s"""SELECT ${SqlText.columns[Thread]("t")} FROM threads t JOIN boards b ON b.board_id = t.board_id
WHERE b.categories_id = ?1 AND t.status = 'active' AND (t.last_posted_at, t.board_id, t.thread_key) < (?2, ?3, ?4)
ORDER BY t.last_posted_at DESC, t.board_id DESC, t.thread_key DESC LIMIT ?5""",
      (categoryId +: cursorParams(after) :+ limit)*
    )

  /**
    * スレッドタイトルに語句を含むスレッドを、更新の新しい順に取得します
    *
    * 全スレッドを読む
    * 更新順のインデックスは表との往復で遅くなるので、`+` を付けて使わせない
    *
    * @param env Workersの実行環境
    * @param text 語句
    * @param after 前のページの最後のスレッドの位置（最初のページはNone）
    * @param limit 件数
    * @return 停止中と削除済みを除くスレッド
    */
  def search(env: WorkerEnv)(text: String, after: Option[ThreadCursor], limit: Int): Future[Vector[Thread]] = sql(env).all[Thread](
    s"""SELECT $columns FROM threads WHERE instr(subject, ?1) > 0 AND status = 'active' AND (+last_posted_at, board_id, thread_key) < (?2, ?3, ?4)
ORDER BY +last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?5""",
    (text +: cursorParams(after) :+ limit)*
  )

  /**
    * 同じスレッドタイトルのスレッドが直近に立ったかを調べます
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param subject スレッドタイトル
    * @param since このスレッドキーより後を対象にする
    * @return 同じタイトルのスレッドがあるか
    */
  def existsSubject(env: WorkerEnv)(board: BoardId, subject: ThreadTitle, since: ThreadKey): Future[Boolean] = sql(env).values[ThreadKey](
    "SELECT thread_key FROM threads WHERE board_id = ?1 AND thread_key > ?2 AND subject = ?3 LIMIT 1",
    board.value,
    since.value,
    subject.value
  ).map(_.nonEmpty)

  /**
    * 板で最後に立ったスレッドのキーを取得します
    *
    * 全板共通スレッドのキーは時刻より大きいことがあるため、上限を指定する
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param until このスレッドキー以前を対象にする
    * @return スレッドキー
    */
  def findLatestKey(env: WorkerEnv)(board: BoardId, until: ThreadKey): Future[Option[ThreadKey]] = sql(env).values[Option[ThreadKey]](
    "SELECT max(thread_key) AS thread_key FROM threads WHERE board_id = ?1 AND thread_key <= ?2",
    board.value,
    until.value
  ).map(_.headOption.flatten)

  /**
    * 直近のスレ立てを数えます
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param since このスレッドキーより後を対象にする
    * @param createrId 作成者ID
    * @return スレ立て数
    */
  def countCreated(env: WorkerEnv)(board: BoardId, since: ThreadKey, createrId: Option[String]): Future[ThreadCreationCount] =
    sql(env).first[ThreadCreationCount](
      "SELECT count(*) AS total, coalesce(sum(creater_id = ?3), 0) AS own FROM threads WHERE board_id = ?1 AND thread_key > ?2",
      board.value,
      since.value,
      createrId
    ).map(_.getOrElse(ThreadCreationCount(0, 0)))

  /**
    * 板のスレッド一覧を更新の新しい順に取得します
    *
    * Board DOのキャッシュに無ければBBS D1から読み、キャッシュする
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @return スレッド一覧
    */
  def list(env: WorkerEnv)(board: BoardId): Future[ThreadList] = {
    val stub = boardStub(env, board)
    stub.getThreads().toFuture.flatMap { cached =>
      cached.threads.fold {
        for {
          loaded <- listByBoard(env)(board, listLimit)
          _ <- stub.cacheThreads(loaded.map(SqlRow[Thread].encode).toJSArray, cached.revision).toFuture
        } yield loaded
      }(rows => Future.successful(rows.toVector.map(SqlRow[Thread].decode))).map(ThreadList(_, cached.changedAt.toLong))
    }
  }

  /**
    * スレッドの変更を板のスレッド一覧のキャッシュに反映します
    *
    * BBS D1の更新後に呼ぶこと
    * 停止・削除したスレッドと一覧に無いスレッドは、次の取得でBBS D1から読み直して反映する
    *
    * @param env Workersの実行環境
    * @param thread 変更後のスレッド
    */
  def updateList(env: WorkerEnv)(thread: Thread): Future[Unit] = {
    val stub = boardStub(env, thread.boardId)
    if (thread.isListed) stub.putThread(SqlRow[Thread].encode(thread)).toFuture
    else stub.clearThreads().toFuture
  }

  /**
    * 板のスレッド一覧のキャッシュを捨てます
    *
    * 次の取得でBBS D1から読み直す
    *
    * @param env Workersの実行環境
    * @param board 板ID
    */
  def reloadList(env: WorkerEnv)(board: BoardId): Future[Unit] = boardStub(env, board).clearThreads().toFuture

  /**
    * スレ立ての履歴を追加します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param entry スレ立ての履歴
    */
  def addTatesugi(env: WorkerEnv)(board: BoardId, entry: RegulationRecord): Future[Unit] =
    boardStub(env, board).addThreadTatesugi(SqlRow[RegulationRecord].encode(entry)).toFuture

  /**
    * 直近のスレ立ての履歴を新しい順に取得します（BBS_THREAD_TATESUGI）
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param count 件数
    * @return スレ立ての履歴
    */
  def listTatesugi(env: WorkerEnv)(board: BoardId, count: Int): Future[Vector[RegulationRecord]] =
    boardStub(env, board).listThreadTatesugi(count).toFuture.map(_.toVector.map(SqlRow[RegulationRecord].decode))

  /**
    * 一覧の位置を、最終書き込み時刻・板ID・スレッドキーの順のSQLの値にします
    *
    * 最初のページでは、すべてのスレッドより新しい位置にする
    *
    * @param after 前のページの最後のスレッドの位置
    * @return 最終書き込み時刻、板ID、スレッドキー
    */
  private def cursorParams(after: Option[ThreadCursor]): Vector[SqlParam] =
    after.fold(Vector[SqlParam](latestTime, "", 0))(cursor => Vector(cursor.lastPostedAt, cursor.boardId.value, cursor.threadKey.value))

  private def boardStub(env: WorkerEnv, board: BoardId): BoardV2DoStub = env.BOARD_DO.get(env.BOARD_DO.idFromName(board.value))
}
