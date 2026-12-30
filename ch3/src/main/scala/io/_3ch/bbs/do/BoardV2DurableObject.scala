package io._3ch.bbs.durable

import io._3ch.bbs.domain.entity.{FeedPost, Thread, ThreadTatesugi}
import io._3ch.bbs.durable.schema.{BoardSchema, DurableSchema}
import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState, WorkerEnv}
import io._3ch.bbs.repository.d1.ThreadCatalogRepository
import io._3ch.bbs.repository.durable.{FeedPostRepository, ThreadTatesugiRepository}
import io._3ch.bbs.repository.sql.{D1Sql, DurableSql, SqlRow}
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 板のスレッド一覧・フィード・スレ立て履歴を管理するDurable Object
  *
  * 1板に1インスタンスが対応する。総合フィードは専用のインスタンス（__top_feed__）が全板のスレッドを持つ
  * 引数と戻り値の行は、エンティティのフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("BoardV2DurableObject", "server")
class BoardV2DurableObject(state: DurableObjectState, env: WorkerEnv) extends DurableObject(state, env) {

  /** Board DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /** recent_feed_posts表 */
  private val feed = new FeedPostRepository(sql)

  /** thread_tatesugi_count表 */
  private val tatesugi = new ThreadTatesugiRepository(sql)

  /** スレッド一覧に載せるスレッドの数 */
  private val threadListLimit = 1000

  /** フィードに残すスレッドの数 */
  private val feedThreadLimit = 500

  /** フィードに残すスレッドごとの最新レスの数 */
  private val feedPostLimit = 3

  /** スレ立て履歴に残す件数 */
  private val tatesugiLimit = 1000

  /** スレッド一覧のキャッシュ。読み込み中の変更も失わないように、読み込みのFutureごと持つ */
  private var threads: Option[Future[Vector[Thread]]] = None

  DurableSchema.migrate(sql, BoardSchema.migrations)

  /**
    * 板のスレッド一覧を更新の新しい順に返します
    *
    * 最初の呼び出しでBBS D1から読み、以後はメモリ上の一覧を返す
    * 読み込みに失敗した場合は失敗にし、次の呼び出しで読み直す
    *
    * @param board 板ID
    * @return Promise(スレッドの行)
    */
  def getThreads(board: String): js.Promise[js.Array[js.Dictionary[js.Any]]] = {
    val current = threads.getOrElse {
      val loading = Future(boardId(board)).flatMap(new ThreadCatalogRepository(new D1Sql(env.BBS_DB)).findByBoard(_, threadListLimit))
      threads = Some(loading)
      loading.failed.foreach(_ => threads = None)
      loading
    }
    current.map(encodeAll).toJSPromise
  }

  /**
    * スレッドの変更をメモリ上の一覧に反映します
    *
    * BBS D1の更新後に呼ぶこと
    *
    * @param thread 変更後のスレッドの行
    */
  def putThread(thread: js.Dictionary[js.Any]): js.Promise[Unit] = {
    val changed = SqlRow[Thread].decode(thread)
    threads = threads.map(_.map(Thread.updateList(_, changed, threadListLimit)))
    js.Promise.resolve[Unit](())
  }

  /** メモリ上のスレッド一覧を捨てます。BBS D1を直接変更したときに使う */
  def clearThreads(): js.Promise[Unit] = {
    threads = None
    js.Promise.resolve[Unit](())
  }

  /**
    * フィードにレスを追加します
    *
    * スレッドごとに>>1と最新のレスだけを残し、更新の古いスレッドは削除する
    * >>1が無いスレッドは新着レスに出ないので、初めて載せるスレッドでは>>1も渡すこと
    *
    * @param posts レスの行
    */
  def putFeedPosts(posts: js.Array[js.Dictionary[js.Any]]): js.Promise[Unit] = {
    val decoded = posts.toVector.map(SqlRow[FeedPost].decode)
    sql.transaction {
      decoded.foreach(feed.upsert)
      decoded.groupMapReduce(post => (post.boardId, post.threadKey))(_.resNo)(math.max).foreach { case ((board, key), last) =>
        feed.trimPosts(board, key, last, feedPostLimit)
      }
      feed.trimThreads(feedThreadLimit)
    }
    js.Promise.resolve[Unit](())
  }

  /** フィードの>>1に載せるPV数と同時接続数を更新します */
  def updateFeedCounts(board: String, key: Double, pv: Int, ccu: Int): js.Promise[Unit] =
    Future(feed.updateCounts(boardId(board), threadKey(key), pv, ccu)).toJSPromise

  /** フィードを更新の新しい順に limit スレッド分返します。スレッド内はレス番号順 */
  def getFeed(limit: Int, offset: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](encodeAll(feed.findThreads(limit, offset)))

  /** 新着レスを新しい順に返します */
  def getNewPosts(limit: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](encodeAll(feed.findNewPosts(limit)))

  /** フィードからスレッドを削除します */
  def removeFeedThread(board: String, key: Double): js.Promise[Unit] =
    Future(feed.deleteThread(boardId(board), threadKey(key))).toJSPromise

  /** スレ立ての履歴を追加します */
  def addThreadTatesugi(entry: js.Dictionary[js.Any]): js.Promise[Unit] = Future {
    val decoded = SqlRow[ThreadTatesugi].decode(entry)
    sql.transaction(tatesugi.add(decoded, tatesugiLimit))
  }.toJSPromise

  /** 直近 count 件のスレ立てに同じグループの記録があるかを、ThreadTatesugiMatch の行で返します。省略した項目は一致しない */
  def findThreadTatesugi(
      count: Int,
      asn: js.UndefOr[Double],
      region: js.UndefOr[String],
      device: js.UndefOr[String]
  ): js.Promise[js.Dictionary[js.Any]] = js.Promise.resolve[js.Dictionary[js.Any]](
    encode(tatesugi.findMatch(count, asn.toOption.map(_.toLong), region.toOption, device.toOption))
  )

  private def boardId(value: String): BoardId = BoardId.create(value).fold(message => throw new IllegalArgumentException(message), identity)

  private def threadKey(value: Double): ThreadKey =
    ThreadKey.create(value.toLong).fold(message => throw new IllegalArgumentException(message), identity)

  private def encode[A](value: A)(using row: SqlRow[A]): js.Dictionary[js.Any] = row.encode(value)

  private def encodeAll[A](values: Vector[A])(using row: SqlRow[A]): js.Array[js.Dictionary[js.Any]] = values.map(row.encode).toJSArray
}
