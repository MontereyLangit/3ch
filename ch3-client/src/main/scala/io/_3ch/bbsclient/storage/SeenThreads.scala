package io._3ch.bbsclient.storage

import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/**
  * スレごとの既読レス数（ここまで読んだ）
  *
  * IndexedDBに保存し、変更を他のタブにも伝える
  * キーは板IDとスレキーをスラッシュでつないだ文字列
  * IndexedDBが使えない場合は、何も記録していないものとして扱う
  */
private[bbsclient] object SeenThreads {

  /** データベースの名前 */
  private val DatabaseName = "3ch"

  /** 既読レス数を入れるオブジェクトストアの名前 */
  private val StoreName = "seenThreads"

  /** 他のタブに変更を伝えるチャンネルの名前 */
  private val ChannelName = "3ch:seenThreads"

  /** 変更の通知 */
  private trait Change extends js.Object {
    val key: String
    val count: Double
  }

  private lazy val database: Future[dom.IDBDatabase] = {
    val opened = Promise[dom.IDBDatabase]()
    Try {
      val request = dom.window.indexedDB.toOption.getOrElse(throw new IllegalStateException("IndexedDB is unavailable"))
        .open(DatabaseName, 1)
      request.onupgradeneeded = _ => {
        val _ = request.result.createObjectStore(StoreName)
      }
      request.onsuccess = _ => opened.trySuccess(request.result)
      request.onerror = _ => opened.tryFailure(new IllegalStateException("IndexedDB could not be opened"))
    }.recover { case error => opened.tryFailure(error) }
    opened.future
  }

  /**
    * 保存した既読レス数を返します
    *
    * @param keys スレのキー
    * @return 保存値のあるキーごとの既読レス数（読めなければ空）
    */
  def load(keys: Seq[String]): Future[Map[String, Int]] = database.flatMap { db =>
    val store = db.transaction(js.Array(StoreName), dom.IDBTransactionMode.readonly).objectStore(StoreName)
    Future.traverse(keys) { key =>
      val found = Promise[Option[(String, Int)]]()
      val request = store.get(key)
      request.onsuccess = _ => found.success(Option(request.result).collect { case count: Double => key -> count.toInt })
      request.onerror = _ => found.success(None)
      found.future
    }.map(_.flatten.toMap)
  }.recover { case _ => Map.empty }

  /**
    * 既読レス数を保存し、他のタブに伝えます
    *
    * @param key スレのキー
    * @param count 既読レス数
    */
  def save(key: String, count: Int): Unit = {
    database.foreach { db =>
      Try(db.transaction(js.Array(StoreName), dom.IDBTransactionMode.readwrite).objectStore(StoreName).put(count, key))
    }
    val saved = count.toDouble
    val changed = key
    openChannel().foreach { channel =>
      channel.postMessage(new Change {
        val key = changed
        val count = saved
      })
      channel.close()
    }
  }

  /**
    * 既読レス数の変更を受け取ります
    *
    * @param onChange 変更されたスレのキーと既読レス数を受け取る処理
    * @return 受け取りをやめる処理
    */
  def subscribe(onChange: (String, Int) => Unit): () => Unit = openChannel().fold(() => ()) { channel =>
    channel.onmessage = event => {
      val change = event.data.asInstanceOf[Change]
      onChange(change.key, change.count.toInt)
    }
    () => channel.close()
  }

  private def openChannel(): Option[dom.BroadcastChannel] = Try(new dom.BroadcastChannel(ChannelName)).toOption
}
