package io._3ch.bbs.durable

import io._3ch.bbs.domain.entity.{Post, PosterLog, ThreadMeta, ThreadPostCount, ThreadStatus}
import io._3ch.bbs.durable.schema.{DurableSchema, ThreadSchema}
import io._3ch.bbs.durable.support.{DurableAlarm, DurableSql}
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState, ThreadAppendResult}
import io._3ch.bbs.external.sql.{SqlRow, SqlText}
import io._3ch.bbs.external.sql.EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * スレッドのレスと投稿者情報を管理するDurable Object
  *
  * 1スレッドに1インスタンスが対応し、レス・投稿者情報・PV数・状態の正本を持つ
  * 引数と戻り値の行は、エンティティのフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("ThreadV2DurableObject", "server")
class ThreadV2DurableObject(state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  /** Thread DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /** posts表から読む列 */
  private val postColumns = SqlText.columns[Post]()

  /** logs表から読む列 */
  private val logColumns = SqlText.columns[PosterLog]()

  DurableSchema.migrate(sql, ThreadSchema.migrations)

  /**
    * レスと投稿者情報を追記します
    *
    * レス番号は渡された値によらず、このDOで採番する
    * 停止・削除済み、スレ立てで既にスレッドがある、返信でスレッドが無い場合は拒否する
    *
    * @param post レス
    * @param log 投稿者情報
    * @param creating スレ立てによる書き込みか
    * @return Promise(確定したレス番号または拒否の理由)
    */
  def append(post: js.Dictionary[js.Any], log: js.Dictionary[js.Any], creating: Boolean): js.Promise[ThreadAppendResult] = {
    val decodedPost = SqlRow[Post].decode(post)
    val decodedLog = SqlRow[PosterLog].decode(log)
    val outcome = sql.transaction {
      val number = sql.values[Int]("SELECT coalesce(max(res_no), 0) + 1 AS next_res_no FROM posts").headOption.getOrElse(1)
      findMeta().writeRejection(number, creating).toLeft {
        sql.insert("posts", decodedPost.copy(resNo = number))
        sql.insert("logs", decodedLog.copy(resNo = number))
        number
      }
    }
    val result = new ThreadAppendResult {
      val resNo: js.UndefOr[Int] = outcome.toOption.orUndefined
      val rejection: js.UndefOr[String] = outcome.left.toOption.map(_.code).orUndefined
    }
    val scheduled = if (outcome.isRight) DurableAlarm.schedule(state, nextLogExpiry()) else Future.unit
    scheduled.map(_ => result).toJSPromise
  }

  /** すべてのレスをレス番号順に返します */
  def getPosts(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[Post](s"SELECT $postColumns FROM posts ORDER BY res_no")
  )

  /** from 以上 to 以下のレスをレス番号順に返します */
  def getPostsBetween(from: Int, to: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[Post](s"SELECT $postColumns FROM posts WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no", from, to)
  )

  /** 最新のレスを limit 件、レス番号順に返します */
  def getLatestPosts(limit: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[Post](s"SELECT $postColumns FROM posts ORDER BY res_no DESC LIMIT ?1", limit).reverse
  )

  /**
    * レスの表示内容を差し替えます（あぼーん）
    *
    * スレッドタイトルと書き込み時刻は変えない
    *
    * @param post 差し替え後のレス
    * @return Promise(差し替えたか)
    */
  def replacePost(post: js.Dictionary[js.Any]): js.Promise[Boolean] = {
    val decoded = SqlRow[Post].decode(post)
    js.Promise.resolve[Boolean](sql.values[Int](
      "UPDATE posts SET name = ?2, mail = ?3, date = ?4, id = ?5, message = ?6 WHERE res_no = ?1 RETURNING res_no",
      decoded.resNo,
      decoded.name,
      decoded.mail,
      decoded.date,
      decoded.id,
      decoded.message
    ).nonEmpty)
  }

  /** レスの投稿者情報を返します。無い場合と保存期限が切れた場合は空 */
  def getPosterLog(resNo: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PosterLog](s"SELECT $logColumns FROM logs WHERE res_no = ?1", resNo)
  )

  /** アカウントまたはIPが同じ投稿者情報をレス番号順に返します。省略した項目では探さない */
  def getPosterLogs(accountId: js.UndefOr[String], ip: js.UndefOr[String]): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[PosterLog](
      s"SELECT $logColumns FROM logs WHERE account_id = ?1 OR ip = ?2 ORDER BY res_no",
      accountId.toOption,
      ip.toOption
    )
  )

  /** since より後の書き込みのうち最新 limit 件を数え、ThreadPostCount の行を返します */
  def countRecentPosts(
      since: Double,
      limit: Int,
      accountId: js.UndefOr[String],
      ip: js.UndefOr[String]
  ): js.Promise[js.Dictionary[js.Any]] = row(
    sql.all[ThreadPostCount](
      """SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip
FROM (SELECT account_id, ip FROM logs WHERE created_at > ?1 ORDER BY res_no DESC LIMIT ?2)""",
      since,
      limit,
      accountId.toOption,
      ip.toOption
    ).headOption.getOrElse(ThreadPostCount(0, 0, 0))
  )

  /** PV数と状態を ThreadMeta の行で返します */
  def getMeta(): js.Promise[js.Dictionary[js.Any]] = row(findMeta())

  /** PV数を加算し、加算後の値を返します */
  def addPageViews(count: Int): js.Promise[Int] = js.Promise.resolve[Int](
    sql.values[Int](
      "INSERT INTO meta(id, pv_count) VALUES (1, ?1) ON CONFLICT(id) DO UPDATE SET pv_count = pv_count + excluded.pv_count RETURNING pv_count",
      count
    ).headOption.getOrElse(0)
  )

  /** 状態を変更します。status は ThreadStatus のコードで、未知の値は失敗にする */
  def setStatus(status: String): js.Promise[Unit] = Future {
    val decoded = ThreadStatus.values.find(_.code == status).getOrElse(throw new IllegalArgumentException("unknown thread status"))
    sql.execute("INSERT INTO meta(id, status) VALUES (1, ?1) ON CONFLICT(id) DO UPDATE SET status = excluded.status", decoded.code)
  }.toJSPromise

  /** 保存期限が切れた投稿者情報を削除し、次の期限にアラームを設定します */
  def alarm(): js.Promise[Unit] = {
    sql.execute("DELETE FROM logs WHERE expires_at <= ?1", js.Date.now())
    DurableAlarm.schedule(state, nextLogExpiry()).toJSPromise
  }

  /** PV数と状態を読む。まだ無ければ初期値 */
  private def findMeta(): ThreadMeta =
    sql.all[ThreadMeta]("SELECT pv_count, status FROM meta WHERE id = 1").headOption.getOrElse(ThreadMeta(0, ThreadStatus.Active))

  /** 最も古いレスの投稿者情報の保存期限。保存期間は一定で、レス番号順に期限が来る前提 */
  private def nextLogExpiry(): Option[Long] = sql.values[Long]("SELECT expires_at FROM logs ORDER BY res_no LIMIT 1").headOption

  private def row[A](value: A)(using codec: SqlRow[A]): js.Promise[js.Dictionary[js.Any]] =
    js.Promise.resolve[js.Dictionary[js.Any]](codec.encode(value))

  private def rows[A](values: Seq[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](values.map(codec.encode).toJSArray)
}
