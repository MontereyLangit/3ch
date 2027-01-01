package io._3ch.bbs.`do`

import io._3ch.bbs.`do`.schema.{DurableSchema, PostRow, PosterLogRow, ThreadMetaRow, ThreadPostCountRow, ThreadSchema, ThreadStateRow}
import io._3ch.bbs.`do`.support.{DurableAlarm, DurableSql}
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState, ThreadAppendResult}
import io._3ch.bbs.external.sql.{SqlRow, SqlText}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * スレッドのレスと投稿者情報を管理するDurable Object
  *
  * 1スレッドに1インスタンスが対応し、レス・投稿者情報・PV数・状態の正本を持つ
  * 引数と戻り値の行は、行モデル（do/schema/）のフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("ThreadV2DurableObject", "server")
class ThreadV2DurableObject(state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  /** Thread DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /** posts表から読む列 */
  private val postColumns = SqlText.columns[PostRow]()

  /** logs表から読む列 */
  private val logColumns = SqlText.columns[PosterLogRow]()

  DurableSchema.migrate(sql, ThreadSchema.migrations)
  sql.execute("INSERT INTO meta(id) VALUES (1) ON CONFLICT(id) DO NOTHING")

  /**
    * スレッドが expected の状態の場合だけ、レスと投稿者情報を追記します
    *
    * レス番号は渡された値によらず、このDOで採番する
    * 状態の確認から追記までを1つのトランザクションで行う
    * 同じObject IDのレスが保存済みなら、状態によらず追記せずにそのレス番号を返す
    *
    * @param post レスの行
    * @param log 投稿者情報の行
    * @param expected 追記の条件とするスレッドの状態の行
    * @return Promise(確定したレス番号と、追記前の状態。状態が違えばレス番号は undefined)
    */
  def append(
      post: js.Dictionary[js.Any],
      log: js.Dictionary[js.Any],
      expected: js.Dictionary[js.Any]
  ): js.Promise[ThreadAppendResult] = {
    val decodedPost = SqlRow[PostRow].decode(post)
    val decodedLog = SqlRow[PosterLogRow].decode(log)
    val condition = SqlRow[ThreadStateRow].decode(expected)
    val (current, existing, appended) = sql.transaction {
      val last = sql.values[Int]("SELECT coalesce(max(res_no), 0) AS last_res_no FROM posts").headOption.getOrElse(0)
      val next = last + 1
      val found = ThreadStateRow(findMeta().status, last)
      val existing = decodedPost.objectId.flatMap(id => sql.values[Int]("SELECT res_no FROM posts WHERE object_id = ?1", id).headOption)
      val appended = Option.when(existing.isEmpty && found == condition) {
        sql.insert("posts", decodedPost.copy(resNo = next))
        sql.insert("logs", decodedLog.copy(resNo = next))
        next
      }
      (found, existing, appended)
    }
    val result = new ThreadAppendResult {
      val resNo: js.UndefOr[Int] = existing.orElse(appended).orUndefined
      val stored: Boolean = existing.isDefined
      val state: js.Dictionary[js.Any] = SqlRow[ThreadStateRow].encode(current)
    }
    val scheduled = if (appended.isDefined) DurableAlarm.schedule(state, nextLogExpiry()) else Future.unit
    scheduled.map(_ => result).toJSPromise
  }

  /**
    * すべてのレスをレス番号順に返します
    *
    * @return Promise(レスの行)
    */
  def getPosts(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PostRow](s"SELECT $postColumns FROM posts ORDER BY res_no")
  )

  /**
    * from 以上 to 以下のレスをレス番号順に返します
    *
    * @param from 先頭のレス番号
    * @param to 末尾のレス番号
    * @return Promise(レスの行)
    */
  def getPostsBetween(from: Int, to: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PostRow](s"SELECT $postColumns FROM posts WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no", from, to)
  )

  /**
    * 最新のレスを limit 件、レス番号順に返します
    *
    * @param limit 件数の上限
    * @return Promise(レスの行)
    */
  def getLatestPosts(limit: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PostRow](s"SELECT $postColumns FROM posts ORDER BY res_no DESC LIMIT ?1", limit).reverse
  )

  /**
    * レスの表示内容を差し替えます
    *
    * スレッドタイトルと書き込み時刻は変えず、変更したことを is_revised に残す
    *
    * @param post 差し替え後のレス
    * @return Promise(差し替えたか)
    */
  def replacePost(post: js.Dictionary[js.Any]): js.Promise[Boolean] = {
    val decoded = SqlRow[PostRow].decode(post)
    js.Promise.resolve[Boolean](sql.values[Int](
      "UPDATE posts SET name = ?2, mail = ?3, date = ?4, id = ?5, message = ?6, is_revised = 1 WHERE res_no = ?1 RETURNING res_no",
      decoded.resNo,
      decoded.name,
      decoded.mail,
      decoded.date,
      decoded.id,
      decoded.message
    ).nonEmpty)
  }

  /**
    * >>1の本文の末尾に文字列を足し、変更したことを is_revised に残します
    *
    * @param text 足す文字列（整形済み）
    * @return Promise(足したか)
    */
  def appendToFirstPost(text: String): js.Promise[Boolean] = js.Promise.resolve[Boolean](
    sql.values[Int]("UPDATE posts SET message = message || ?1, is_revised = 1 WHERE res_no = 1 RETURNING res_no", text).nonEmpty
  )

  /**
    * レスの投稿者情報を返します
    *
    * 無い場合と保存期限が切れた場合は空
    *
    * @param resNo レス番号
    * @return Promise(投稿者情報の行)
    */
  def getPosterLog(resNo: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PosterLogRow](s"SELECT $logColumns FROM logs WHERE res_no = ?1", resNo)
  )

  /**
    * アカウントまたはIPが同じ投稿者情報をレス番号順に返します
    *
    * 省略した項目では探さない
    *
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return Promise(投稿者情報の行)
    */
  def getPosterLogs(accountId: js.UndefOr[String], ip: js.UndefOr[String]): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PosterLogRow](
      s"SELECT $logColumns FROM logs WHERE account_id = ?1 OR ip = ?2 ORDER BY res_no",
      accountId.toOption,
      ip.toOption
    )
  )

  /**
    * 全レスの投稿者情報をレス番号順に返します
    *
    * @return Promise(投稿者情報の行)
    */
  def getAllPosterLogs(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PosterLogRow](s"SELECT $logColumns FROM logs ORDER BY res_no")
  )

  /**
    * 別のスレッドのレスと投稿者情報を、レス番号を変えずに保存します
    *
    * レスが1つでもあれば保存しない
    * 移動元も一緒に記録し、同じ移動元からの再実行を見分ける
    *
    * @param source 移動元のスレッド（板ID/スレッドキー）
    * @param posts レスの行
    * @param logs 投稿者情報の行
    * @return Promise(同じ移動元の内容を、今回または以前に保存したか)
    */
  def importPosts(
      source: String,
      posts: js.Array[js.Dictionary[js.Any]],
      logs: js.Array[js.Dictionary[js.Any]]
  ): js.Promise[Boolean] = {
    val postRows = posts.toVector.map(SqlRow[PostRow].decode)
    val logRows = logs.toVector.map(SqlRow[PosterLogRow].decode)
    val imported = sql.transaction {
      val empty = sql.values[Int]("SELECT count(*) AS posts FROM posts").headOption.contains(0)
      if (empty) {
        postRows.foreach(sql.insert("posts", _))
        logRows.foreach(sql.insert("logs", _))
        sql.execute("INSERT INTO import_source(id, thread) VALUES (1, ?1) ON CONFLICT(id) DO UPDATE SET thread = excluded.thread", source)
      }
      sql.values[String]("SELECT thread FROM import_source WHERE id = 1").contains(source)
    }
    val scheduled = if (imported) DurableAlarm.schedule(state, nextLogExpiry()) else Future.unit
    scheduled.map(_ => imported).toJSPromise
  }

  /**
    * since より後の書き込みのうち最新 limit 件を数え、ThreadPostCount の行を返します
    *
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 件数の上限
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return Promise(書き込み数の行)
    */
  def countRecentPosts(
      since: Double,
      limit: Int,
      accountId: js.UndefOr[String],
      ip: js.UndefOr[String]
  ): js.Promise[js.Dictionary[js.Any]] = row(
    sql.all[ThreadPostCountRow](
      """SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip
FROM (SELECT account_id, ip FROM logs WHERE created_at > ?1 ORDER BY res_no DESC LIMIT ?2)""",
      since,
      limit,
      accountId.toOption,
      ip.toOption
    ).headOption.getOrElse(ThreadPostCountRow(0, 0, 0))
  )

  /**
    * PV数と状態を ThreadMeta の行で返します
    *
    * @return Promise(PV数と状態の行)
    */
  def getMeta(): js.Promise[js.Dictionary[js.Any]] = row(findMeta())

  /**
    * PV数を加算し、加算後の値を返します
    *
    * @param count 加算するPV数
    * @return Promise(加算後のPV数)
    */
  def addPageViews(count: Int): js.Promise[Int] = js.Promise.resolve[Int](
    sql.values[Int](
      "UPDATE meta SET pv_count = pv_count + ?1 WHERE id = 1 RETURNING pv_count",
      count
    ).headOption.getOrElse(0)
  )

  /**
    * 状態を変更します
    *
    * 未知の値は表の制約で失敗にする
    *
    * @param status 状態（ThreadStatusのコード）
    */
  def setStatus(status: String): js.Promise[Unit] =
    Future(sql.execute("UPDATE meta SET status = ?1 WHERE id = 1", status)).toJSPromise

  /**
    * 保存期限が切れた投稿者情報を削除し、次の期限にアラームを設定します
    */
  def alarm(): js.Promise[Unit] = {
    sql.execute("DELETE FROM logs WHERE expires_at <= ?1", js.Date.now())
    DurableAlarm.schedule(state, nextLogExpiry()).toJSPromise
  }

  private def findMeta(): ThreadMetaRow = sql.all[ThreadMetaRow]("SELECT pv_count, status FROM meta WHERE id = 1").headOption
    .getOrElse(throw new IllegalStateException("meta表の行がありません"))

  /**
    * 投稿者情報の保存期限のうち、最も早いもの
    *
    * 先に作られた投稿が遅れて届くことがあり、期限はレス番号順に来るとは限らない
    */
  private def nextLogExpiry(): Option[Long] =
    sql.values[Option[Long]]("SELECT min(expires_at) AS expires_at FROM logs").headOption.flatten

  private def row[A](value: A)(using codec: SqlRow[A]): js.Promise[js.Dictionary[js.Any]] =
    js.Promise.resolve[js.Dictionary[js.Any]](codec.encode(value))

  private def rows[A](values: Seq[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](values.map(codec.encode).toJSArray)
}
