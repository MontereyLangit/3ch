package io._3ch.bbs.durable

import io._3ch.bbs.domain.entity.{Post, PosterLog, ThreadStatus}
import io._3ch.bbs.durable.schema.{DurableSchema, ThreadSchema}
import io._3ch.bbs.durable.support.DurableAlarm
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState, ThreadAppendResult}
import io._3ch.bbs.repository.durable.{PostRepository, PosterLogRepository, ThreadMetaRepository}
import io._3ch.bbs.repository.sql.{DurableSql, SqlRow}
import io._3ch.bbs.repository.sql.EntityRows.given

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

  /** posts表 */
  private val posts = new PostRepository(sql)

  /** logs表 */
  private val logs = new PosterLogRepository(sql)

  /** meta表 */
  private val meta = new ThreadMetaRepository(sql)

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
      val number = posts.nextResNo()
      meta.find().writeRejection(number, creating).toLeft {
        posts.insert(decodedPost.copy(resNo = number))
        logs.insert(decodedLog.copy(resNo = number))
        number
      }
    }
    val result = new ThreadAppendResult {
      val resNo: js.UndefOr[Int] = outcome.toOption.orUndefined
      val rejection: js.UndefOr[String] = outcome.left.toOption.map(_.code).orUndefined
    }
    val scheduled = if (outcome.isRight) DurableAlarm.schedule(state, logs.nextExpiry()) else Future.unit
    scheduled.map(_ => result).toJSPromise
  }

  /** すべてのレスをレス番号順に返します */
  def getPosts(): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(posts.findAll())

  /** from 以上 to 以下のレスをレス番号順に返します */
  def getPostsBetween(from: Int, to: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(posts.findBetween(from, to))

  /** 最新のレスを limit 件、レス番号順に返します */
  def getLatestPosts(limit: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(posts.findLatest(limit))

  /**
    * レスの表示内容を差し替えます（あぼーん）
    *
    * スレッドタイトルと書き込み時刻は変えない
    *
    * @param post 差し替え後のレス
    * @return Promise(差し替えたか)
    */
  def replacePost(post: js.Dictionary[js.Any]): js.Promise[Boolean] =
    js.Promise.resolve[Boolean](posts.replace(SqlRow[Post].decode(post)))

  /** レスの投稿者情報を返します。無い場合と保存期限が切れた場合は空 */
  def getPosterLog(resNo: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(logs.find(resNo).toList)

  /** アカウントまたはIPが同じ投稿者情報をレス番号順に返します。省略した項目では探さない */
  def getPosterLogs(accountId: js.UndefOr[String], ip: js.UndefOr[String]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    rows(logs.findByPoster(accountId.toOption, ip.toOption))

  /** since より後の書き込みのうち最新 limit 件を数え、ThreadPostCount の行を返します */
  def countRecentPosts(
      since: Double,
      limit: Int,
      accountId: js.UndefOr[String],
      ip: js.UndefOr[String]
  ): js.Promise[js.Dictionary[js.Any]] = row(logs.countRecent(since.toLong, limit, accountId.toOption, ip.toOption))

  /** PV数と状態を ThreadMeta の行で返します */
  def getMeta(): js.Promise[js.Dictionary[js.Any]] = row(meta.find())

  /** PV数を加算し、加算後の値を返します */
  def addPageViews(count: Int): js.Promise[Int] = js.Promise.resolve[Int](meta.addPageViews(count))

  /** 状態を変更します。status は ThreadStatus のコードで、未知の値は失敗にする */
  def setStatus(status: String): js.Promise[Unit] = Future {
    meta.setStatus(ThreadStatus.values.find(_.code == status).getOrElse(throw new IllegalArgumentException("unknown thread status")))
  }.toJSPromise

  /** 保存期限が切れた投稿者情報を削除し、次の期限にアラームを設定します */
  def alarm(): js.Promise[Unit] = {
    logs.deleteExpired(js.Date.now().toLong)
    DurableAlarm.schedule(state, logs.nextExpiry()).toJSPromise
  }

  private def row[A](value: A)(using codec: SqlRow[A]): js.Promise[js.Dictionary[js.Any]] =
    js.Promise.resolve[js.Dictionary[js.Any]](codec.encode(value))

  private def rows[A](values: Seq[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](values.map(codec.encode).toJSArray)
}
