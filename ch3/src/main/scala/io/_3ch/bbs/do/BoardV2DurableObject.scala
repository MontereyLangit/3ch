package io._3ch.bbs.`do`

import io._3ch.bbs.`do`.schema.{BoardSchema, DurableSchema, FeedPostRow, NewPostRow, ThreadRow, ThreadTatesugiMatchRow, ThreadTatesugiRow}
import io._3ch.bbs.`do`.support.DurableSql
import io._3ch.bbs.external.cloudflare.{CachedThreads, DurableObject, DurableObjectState, ReservedPost}
import io._3ch.bbs.external.sql.{SqlRow, SqlText}
import io._3ch.bbs.external.web.GlobalCrypto

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.typedarray.Uint8Array

/**
  * 板のスレッド一覧・フィード・スレ立て履歴を管理するDurable Object
  *
  * 1板に1インスタンスが対応する。総合フィードは専用のインスタンス（__top_feed__）が全板のスレッドを持つ
  * 引数と戻り値の行は、行モデル（do/schema/）のフィールドを列名（スネークケース）にしたオブジェクトで受け渡す
  *
  * @param state Durable Objectの状態
  * @param env Workersの実行環境
  */
@JSExportTopLevel("BoardV2DurableObject", "server")
class BoardV2DurableObject(state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  /** Board DOのSQLite */
  private val sql = new DurableSql(state.storage)

  /** フィードに残すスレッドの数 */
  private val feedThreadLimit = 500

  /** フィードに残すスレッドごとの最新レスの数 */
  private val feedPostLimit = 3

  /** スレ立て履歴に残す件数 */
  private val tatesugiLimit = 1000

  /**
    * スレッド一覧のキャッシュ
    *
    * まだ受け取っていなければNone
    */
  private var threads: Option[Vector[ThreadRow]] = None

  /**
    * スレッド一覧の版
    *
    * 変更のたびに増やす
    */
  private var threadsRevision = 0

  /** 投稿枠を解放しなかったときに、自動で捨てるまでの時間（ミリ秒） */
  private val reservationLifetime = 60000

  /**
    * 規制の判定から記録までの間にある投稿の投稿枠
    *
    * 確保した順に、IDと投稿者の行を持つ
    */
  private var reservations: Vector[(Double, js.Dictionary[js.Any])] = Vector.empty

  DurableSchema.migrate(sql, BoardSchema.migrations)

  /**
    * スレッド一覧のキャッシュを更新の新しい順に返します
    *
    * まだ受け取っていなければ threads は undefined
    *
    * @return Promise(スレッド一覧と版)
    */
  def getThreads(): js.Promise[CachedThreads] = js.Promise.resolve[CachedThreads](new CachedThreads {
    val threads: js.UndefOr[js.Array[js.Dictionary[js.Any]]] = BoardV2DurableObject.this.threads.map(encodeAll).orUndefined
    val revision: Int = threadsRevision
  })

  /**
    * BBS D1から読んだスレッド一覧をキャッシュします
    *
    * 読み込み中に変更があった場合は、古い内容で上書きしないように何もしない
    *
    * @param loaded スレッドの行。更新の新しい順
    * @param revision 読み込む前に getThreads が返した版
    */
  def cacheThreads(loaded: js.Array[js.Dictionary[js.Any]], revision: Int): js.Promise[Unit] = Future {
    if (revision == threadsRevision) threads = Some(loaded.toVector.map(SqlRow[ThreadRow].decode))
  }.toJSPromise

  /**
    * キャッシュしたスレッド一覧の1スレッドを更新し、更新の新しい順に並べ直します
    *
    * レス数がキャッシュより少ない行は、遅れて届いた古い内容とみなして無視する
    * キャッシュに無いスレッドは、新しいスレッドか、削除後に遅れて届いた更新かを区別できないため、キャッシュを捨てて読み直させる
    *
    * @param thread 変更後のスレッドの行
    */
  def putThread(thread: js.Dictionary[js.Any]): js.Promise[Unit] = Future {
    val changed = SqlRow[ThreadRow].decode(thread)
    changeThreads(_.flatMap { current =>
      val (same, others) = current.partition(_.threadKey == changed.threadKey)
      same.headOption.map(cached => if (cached.resnum > changed.resnum) current else (changed +: others).sortBy(-_.lastPostedAt))
    })
  }.toJSPromise

  /**
    * スレッド一覧のキャッシュを捨てます
    *
    * スレッドを削除したときと、BBS D1を直接変更したときに使う
    */
  def clearThreads(): js.Promise[Unit] = Future(changeThreads(_ => None)).toJSPromise

  /**
    * 投稿枠を確保し、先に確保された投稿枠の投稿者を返します
    *
    * 記録が済んだら [[releasePost]] で解放すること
    * 解放されない投稿枠は、一定時間が過ぎたら捨てる
    *
    * @param poster 投稿者の行
    * @return Promise(投稿枠のIDと、先に確保された投稿枠の投稿者の行)
    */
  def reservePost(poster: js.Dictionary[js.Any]): js.Promise[ReservedPost] = {
    val now = js.Date.now()
    val current = reservations.filter { case (reserved, _) => reserved > now - reservationLifetime }
    // 確保した時刻をIDにし、同じ時刻の投稿枠があれば重ならないようにずらす
    val next = current.lastOption.fold(now) { case (last, _) => math.max(now, last + 1) }
    reservations = current :+ (next, poster)
    js.Promise.resolve[ReservedPost](new ReservedPost {
      val id: Double = next
      val earlier: js.Array[js.Dictionary[js.Any]] = current.map { case (_, row) => row }.toJSArray
    })
  }

  /**
    * 投稿枠を解放します
    *
    * @param id 投稿枠のID
    */
  def releasePost(id: Double): js.Promise[Unit] = Future {
    reservations = reservations.filterNot { case (reserved, _) => reserved == id }
  }.toJSPromise

  /**
    * 期間ごとのソルトを返します
    *
    * まだ無ければ乱数で作って保存し、期間が前日までに終わったものは消す
    *
    * @param days 期間の日数
    * @param endDay 次の期間が始まる日の番号
    * @param today 今日の日の番号
    * @return Promise(ソルト)
    */
  def resolvePosterSalt(days: Int, endDay: Double, today: Double): js.Promise[String] = Future {
    sql.transaction {
      val random = GlobalCrypto.getRandomValues(new Uint8Array(32)).toSeq.map(byte => f"$byte%02x").mkString
      sql.execute("INSERT INTO poster_salts(days, end_day, salt) VALUES (?1, ?2, ?3) ON CONFLICT DO NOTHING", days, endDay, random)
      sql.execute("DELETE FROM poster_salts WHERE end_day < ?1", today)
      sql.values[String]("SELECT salt FROM poster_salts WHERE days = ?1 AND end_day = ?2", days, endDay).mkString
    }
  }.toJSPromise

  /**
    * フィードにレスを追加します
    *
    * スレッドごとに>>1と最新のレスだけを残し、更新の古いスレッドは削除する
    * >>1が無いスレッドは新着レスに出ないので、初めて載せるスレッドでは>>1も渡すこと
    *
    * @param posts レスの行
    */
  def putFeedPosts(posts: js.Array[js.Dictionary[js.Any]]): js.Promise[Unit] = {
    val decoded = posts.toVector.map(SqlRow[FeedPostRow].decode)
    sql.transaction {
      decoded.foreach(upsertFeedPost)
      decoded.map(post => (post.boardId, post.threadKey)).distinct.foreach(trimFeedPosts)
      trimFeedThreads()
    }
    js.Promise.resolve[Unit](())
  }

  /**
    * フィードの>>1に載せるPV数と同時接続数を更新します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param pv PV数
    * @param ccu 同時接続数
    */
  def updateFeedCounts(board: String, key: Double, pv: Int, ccu: Int): js.Promise[Unit] = Future {
    sql.execute(
      "UPDATE recent_feed_posts SET pv = ?3, ccu = ?4 WHERE board_id = ?1 AND thread_key = ?2 AND res_no = 1",
      board,
      key,
      pv,
      ccu
    )
  }.toJSPromise

  /**
    * フィードを更新の新しい順に limit スレッド分返します
    *
    * スレッド内はレス番号順
    *
    * @param limit スレッドの数
    * @param offset 読み飛ばすスレッドの数
    * @return Promise(フィードのレスの行)
    */
  def getFeed(limit: Int, offset: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[FeedPostRow](
      s"""SELECT ${SqlText.columns[FeedPostRow]("p")} FROM (
  SELECT board_id, thread_key, max(created_at) AS last_posted_at FROM recent_feed_posts
  GROUP BY board_id, thread_key ORDER BY last_posted_at DESC LIMIT ?1 OFFSET ?2
) t JOIN recent_feed_posts p ON p.board_id = t.board_id AND p.thread_key = t.thread_key
ORDER BY t.last_posted_at DESC, p.board_id, p.thread_key, p.res_no""",
      limit,
      offset
    )
  )

  /**
    * 新着レスを新しい順に返します
    *
    * @param limit 件数の上限
    * @return Promise(新着レスの行)
    */
  def getNewPosts(limit: Int): js.Promise[js.Array[js.Dictionary[js.Any]]] = rows(
    sql.all[NewPostRow](
      """SELECT p.board_id, p.thread_key, h.subject AS thread_subject, p.res_no, p.name, p.mail, p.date, p.id, p.message, p.created_at
FROM recent_feed_posts p
JOIN recent_feed_posts h ON h.board_id = p.board_id AND h.thread_key = p.thread_key AND h.res_no = 1
ORDER BY p.created_at DESC LIMIT ?1""",
      limit
    )
  )

  /**
    * フィードからスレッドを削除します
    *
    * @param board 板ID
    * @param key スレッドキー
    */
  def removeFeedThread(board: String, key: Double): js.Promise[Unit] = Future {
    sql.execute("DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2", board, key)
  }.toJSPromise

  /**
    * スレ立ての履歴を追加します
    *
    * @param entry スレ立ての履歴の行
    */
  def addThreadTatesugi(entry: js.Dictionary[js.Any]): js.Promise[Unit] = Future {
    val decoded = SqlRow[ThreadTatesugiRow].decode(entry)
    sql.transaction {
      sql.insert("thread_tatesugi_count", decoded)
      sql.execute(
        "DELETE FROM thread_tatesugi_count WHERE id <= (SELECT id FROM thread_tatesugi_count ORDER BY id DESC LIMIT 1 OFFSET ?1)",
        tatesugiLimit
      )
    }
  }.toJSPromise

  /**
    * 直近 count 件のスレ立てに同じグループの記録があるかを、ThreadTatesugiMatch の行で返します
    *
    * 省略した項目は一致しない
    *
    * @param count 直近の件数
    * @param asn 自律システム番号
    * @param region 都道府県
    * @param device 端末情報
    * @return Promise(一致した項目の行)
    */
  def findThreadTatesugi(
      count: Int,
      asn: js.UndefOr[Double],
      region: js.UndefOr[String],
      device: js.UndefOr[String]
  ): js.Promise[js.Dictionary[js.Any]] = {
    val found = sql.all[ThreadTatesugiMatchRow](
      """SELECT coalesce(max(asn = ?2 AND region = ?3), 0) AS by_isp_range, coalesce(max(asn = ?2), 0) AS by_asn,
       coalesce(max(region = ?3), 0) AS by_region, coalesce(max(device = ?4), 0) AS by_device
FROM (SELECT asn, region, device FROM thread_tatesugi_count ORDER BY id DESC LIMIT ?1)""",
      count,
      asn.toOption,
      region.toOption,
      device.toOption
    ).headOption.getOrElse(ThreadTatesugiMatchRow(byIspRange = false, byAsn = false, byRegion = false, byDevice = false))
    js.Promise.resolve[js.Dictionary[js.Any]](SqlRow[ThreadTatesugiMatchRow].encode(found))
  }

  /**
    * キャッシュを変更し、読み込み中の一覧を受け取らないように版を進めます
    */
  private def changeThreads(change: Option[Vector[ThreadRow]] => Option[Vector[ThreadRow]]): Unit = {
    threads = change(threads)
    threadsRevision += 1
  }

  /**
    * フィードにレスを1件追加します
    *
    * 同じレスがあれば上書きする
    */
  private def upsertFeedPost(post: FeedPostRow): Unit = sql.insert(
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
    * 古いレスが遅れて届いても件数を保つように、保存済みの最大のレス番号を基準にする
    */
  private def trimFeedPosts(board: String, key: Long): Unit = sql.execute(
    """DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2 AND res_no > 1
  AND res_no <= (SELECT max(res_no) FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2) - ?3""",
    board,
    key,
    feedPostLimit
  )

  /**
    * 更新の古いスレッドを削除します
    */
  private def trimFeedThreads(): Unit = sql.execute(
    """DELETE FROM recent_feed_posts WHERE (board_id, thread_key) IN (
  SELECT board_id, thread_key FROM recent_feed_posts GROUP BY board_id, thread_key ORDER BY max(created_at) DESC LIMIT -1 OFFSET ?1
)""",
    feedThreadLimit
  )

  private def rows[A](values: Vector[A])(using codec: SqlRow[A]): js.Promise[js.Array[js.Dictionary[js.Any]]] =
    js.Promise.resolve[js.Array[js.Dictionary[js.Any]]](encodeAll(values))

  private def encodeAll[A](values: Vector[A])(using codec: SqlRow[A]): js.Array[js.Dictionary[js.Any]] =
    values.map(codec.encode).toJSArray
}
