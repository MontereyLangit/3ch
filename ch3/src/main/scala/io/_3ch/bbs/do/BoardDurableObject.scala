package io._3ch.bbs.durable

import io._3ch.bbs.external.cloudflare.{DurableObject, DurableObjectState}
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future
import io._3ch.bbs.external.web.TextEncoder
import io._3ch.bbs.domain.posting.moderation.{PostRateHistory, PostRatePage, ThreadCreationHistory, ThreadCreationLimit}
import io._3ch.bbs.durable.codec.{PostRateCodec, ThreadCreationCodec}
import io._3ch.bbs.durable.support.DurableLock

/**
 * 板のスレッド一覧を管理するDurable Object (BoardDurableObject)
 * 1つの掲示板に対して1つのインスタンスが対応します。
 */
@JSExportTopLevel("BoardDurableObject", "server")
class BoardDurableObject(val state: DurableObjectState, env: js.Any) extends DurableObject(state, env) {

  private val creationPageSize = 64
  private val creationHistoryLimit = 8000
  private val creationPageCountKey = "threadCreationPageCount"
  private def creationPageKey(index: Int): String = s"threadCreationHistory:$index"

  private def creationHistory(): Future[ThreadCreationHistory] = {
    state.storage.get[Int](creationPageCountKey).toFuture.flatMap { count =>
      val keys = (0 until count.getOrElse(0)).map(creationPageKey)
      Future.sequence(keys.grouped(128).map { batch =>
        state.storage.get(batch.toJSArray).toFuture.map { values =>
          batch.flatMap(key => values.get(key).toList.flatMap(_.asInstanceOf[js.Array[js.Dynamic]].toSeq))
        }
      }.toVector).map(pages => ThreadCreationHistory(pages.flatten.map(ThreadCreationCodec.decodeRecord)))
    }
  }

  private def saveCreationHistory(history: ThreadCreationHistory): Future[Unit] = {
    val pages = history.records.map(ThreadCreationCodec.encodeRecord).grouped(creationPageSize).toVector
    state.storage.get[Int](creationPageCountKey).toFuture.flatMap { previousCount =>
      val values = js.Dictionary[js.Any](creationPageCountKey -> pages.size)
      pages.zipWithIndex.foreach { case (page, index) => values(creationPageKey(index)) = page.toJSArray }
      state.storage.put(values).toFuture.flatMap { _ =>
        Future.sequence((pages.size until previousCount.getOrElse(0)).map(index =>
          state.storage.delete(creationPageKey(index)).toFuture
        )).map(_ => ())
      }
    }
  }

  private def nowSeconds(): Double = js.Date.now() / 1000

  /** スレ立て履歴の判定と予約を直列化する。成功すれば空文字を、拒否すれば [[ThreadCreationRejection.code]] を返す */
  def reserveThreadCreation(key: String, limit: js.Dynamic): js.Promise[String] = DurableLock.serialized(state) {
    val now = nowSeconds()
    val ThreadCreationLimit(settings, request) = ThreadCreationCodec.decodeRequest(limit)
    creationHistory().flatMap { history =>
      history.reserve(key, request, settings, now, creationHistoryLimit) match {
        case Left(rejection) => Future.successful(rejection.code)
        case Right(reserved) => saveCreationHistory(reserved).map(_ => "")
      }
    }
  }.toJSPromise

  def completeThreadCreation(key: String): js.Promise[Unit] = DurableLock.serialized(state) {
    val now = nowSeconds()
    creationHistory().flatMap(history => saveCreationHistory(history.complete(key, now)))
  }.toJSPromise

  def cancelThreadCreation(key: String): js.Promise[Unit] = DurableLock.serialized(state) {
    val now = nowSeconds()
    creationHistory().flatMap(history => saveCreationHistory(history.cancel(key, now)))
  }.toJSPromise

  private val postRateMetaKey = "postRateMeta"
  private def postRatePageKey(number: Int): String = s"postRateHistory:${Math.floorMod(number, PostRateHistory.MaxPages)}"

  /** メタを読み、next が返すページを順に読み足す */
  private def postRateHistory(next: PostRateHistory => Option[Int]): Future[PostRateHistory] = {
    def load(history: PostRateHistory): Future[PostRateHistory] = next(history).fold(Future.successful(history)) { number =>
      state.storage.get[js.Array[js.Dynamic]](postRatePageKey(number)).toFuture.flatMap { page =>
        load(history.withOlder(PostRatePage(number, page.fold(Vector.empty[js.Dynamic])(_.toVector).map(PostRateCodec.decodeRecord))))
      }
    }
    state.storage.get[js.Dynamic](postRateMetaKey).toFuture
      .flatMap(meta => load(PostRateHistory(meta.fold(PostRateHistory.InitialMeta)(PostRateCodec.decodeMeta), Vector.empty)))
  }

  private def postRatePage(page: PostRatePage): (String, js.Any) = postRatePageKey(page.number) ->
    page.records.map(PostRateCodec.encodeRecord).toJSArray

  /** key の記録を含むページまで、新しいページから順に読む */
  private def postRateHistoryWith(key: String): Future[PostRateHistory] =
    postRateHistory(history => if history.pageOf(key).isDefined then None else history.older)

  /**
   * 連投規制の判定と予約を直列化する。許可すれば空文字を、拒否すれば [[PostRateRejection.code]] を返す。
   * settings.enforce が偽のときは、拒否理由を返しつつ予約する
   */
  def reservePost(key: String, entry: js.Dynamic, settings: js.Dynamic): js.Promise[String] = DurableLock.serialized(state) {
    val now = nowSeconds()
    val identity = PostRateCodec.decodeIdentity(entry)
    val (boardSettings, enforce) = PostRateCodec.decodeBoardSettings(settings)
    postRateHistory(_.nextPage(boardSettings, now)).flatMap { history =>
      val reservation = history.reserve(key, identity, boardSettings, enforce, now)
      val saved = reservation.saved.fold(Future.unit) { updated =>
        state.storage.put(js.Dictionary[js.Any](
          (postRateMetaKey -> PostRateCodec.encodeMeta(updated.meta)) +: updated.pages.take(1).map(postRatePage)*
        )).toFuture
      }
      saved.map(_ => reservation.rejection.fold("")(_.code))
    }
  }.toJSPromise

  def completePost(key: String): js.Promise[Unit] = DurableLock.serialized(state) {
    postRateHistoryWith(key).flatMap(_.complete(key).fold(Future.unit)(page =>
      state.storage.put(js.Dictionary[js.Any](postRatePage(page))).toFuture
    ))
  }.toJSPromise

  def cancelPost(key: String): js.Promise[Unit] = DurableLock.serialized(state) {
    postRateHistoryWith(key).flatMap(_.cancel(key).fold(Future.unit)(page =>
      state.storage.put(js.Dictionary[js.Any](postRatePage(page))).toFuture
    ))
  }.toJSPromise

  /**
   * subject.txt形式の文字列を返します。
   */
  def getSubject(): js.Promise[String] =
    state.storage.get[String]("subjectList").toFuture.map(_.getOrElse("")).toJSPromise

  def getRemoved(): js.Promise[js.Array[String]] =
    state.storage.get[js.Array[String]]("removed").toFuture.map(_.getOrElse(js.Array[String]())).toJSPromise

  def removeThread(key: String): js.Promise[Unit] = state.blockConcurrencyWhile(() =>
    (for {
      subject <- getSubject().toFuture
      removed <- getRemoved().toFuture
      lines = subject.split("\n", -1).filter(s => s.nonEmpty && !s.startsWith(s"$key.dat<>"))
      _ <- state.storage.put(js.Dictionary[js.Any](
        "subjectList" -> (if lines.isEmpty then "" else lines.mkString("\n") + "\n"),
        "removed" -> (if removed.contains(key) then removed else removed.concat(js.Array(key)))
      )).toFuture
    } yield ()).toJSPromise
  )

  /**
   * スレッド一覧を更新します。
   * @param data - 更新対象のスレッド情報
   * @param sage - sage投稿の場合はtrue
   * @param maxThreads - 板の最大スレッド数
   */
  def updateThread(
      data: js.Dynamic,
      sage: js.UndefOr[Boolean] = js.undefined,
      maxThreads: js.UndefOr[Double] = js.undefined
  ): js.Promise[Unit] =
    state.blockConcurrencyWhile(() => updateThreadUnlocked(data, sage, maxThreads))

  private def updateThreadUnlocked(data: js.Dynamic, sage: js.UndefOr[Boolean], maxThreads: js.UndefOr[Double]): js.Promise[Unit] =
    getSubject().toFuture.flatMap { subject =>
      var lines = if subject.isEmpty then Vector.empty[String] else subject.split("\n", -1).toVector
      if lines.lastOption.contains("") then lines = lines.dropRight(1) // 最後の空行を除外
      val key = data.key.asInstanceOf[String]
      val index = lines.indexWhere(_.startsWith(s"$key.dat<>"))
      val title = if index >= 0 && (js.isUndefined(data.title) || data.title == null) then {
        // titleがnullの場合は既存の行からタイトルを抽出して使用する
        val old = lines(index)
        old.asInstanceOf[js.Dynamic].substring(old.indexOf("<>") + 2, old.lastIndexOf(" (")).asInstanceOf[String]
      } else js.Dynamic.global.String(data.title).asInstanceOf[String]
      val line = s"$key.dat<>$title (${js.Dynamic.global.String(data.resNum).asInstanceOf[String]})"
      // 既存スレ更新でsageの場合レス数のみ更新
      if index >= 0 && js.Dynamic.global.Boolean(sage).asInstanceOf[Boolean] then lines = lines.patch(index, Seq(line), 1)
      else {
        // 先頭に持ってくる
        if index >= 0 then lines = lines.patch(index, Nil, 1)
        lines = line +: lines
      }
      // 最大スレッド数のデフォルト値を適用
      val limit = if js.isUndefined(maxThreads) || maxThreads.asInstanceOf[js.Any] == null then 700.0 else maxThreads.get
      if lines.length > limit then {
        // Array.slice(0, negative) counts from the end; do not turn it into take(negative).
        val end = if limit < 0 then math.max(0, lines.length + limit.toInt) else limit.toInt
        lines = lines.take(end)
      }
      def render = if lines.isEmpty then "" else lines.mkString("\n") + "\n"
      var result = render
      while new TextEncoder().encode(result).length > 512 * 1024 && lines.nonEmpty do {
        lines = lines.dropRight(1)
        result = render
      }
      state.storage.put("subjectList", result).toFuture
    }.toJSPromise
}
