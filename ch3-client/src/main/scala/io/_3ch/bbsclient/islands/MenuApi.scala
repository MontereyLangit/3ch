package io._3ch.bbsclient.islands

import io._3ch.bbsclient.account.ResponseJson
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板一覧画面のAPI
  */
private[islands] object MenuApi {

  /**
    * スレッド
    *
    * @param url スレッドのURL
    * @param title スレッドタイトル
    * @param count レス数
    * @param postedAt 最終書き込み時刻（Unixミリ秒）
    */
  final case class Thread(url: String, title: String, count: Int, postedAt: Double)

  /**
    * 右サイドバーのスレッド
    *
    * @param trending 勢いの強い順のスレッド
    * @param recent 更新の新しい順のスレッド
    */
  final case class Threads(trending: List[Thread], recent: List[Thread])

  /**
    * 右サイドバーのスレッドを取得します
    *
    * 通信の失敗や中断、JSONの解析失敗時はNone
    *
    * @param signal 中断用のシグナル
    * @return 勢い順と更新順のスレッド一覧
    */
  def fetchThreads(signal: dom.AbortSignal): Future[Option[Threads]] = fetchJson("/api/threads/", signal).map(_.map { body =>
    def read(name: String): List[Thread] = body.list(name).map(thread =>
      Thread(thread.text("url"), thread.text("title"), thread.number("count").toInt, thread.number("postedAt"))
    )
    Threads(read("trending"), read("recent"))
  })

  private def fetchJson(path: String, abort: dom.AbortSignal): Future[Option[ResponseJson]] = {
    val init = new dom.RequestInit {}
    init.signal = abort
    dom.fetch(path, init).toFuture.flatMap { response =>
      if (response.ok) response.text().toFuture.map(ResponseJson.parse) else Future.successful(None)
    }.recover { case _ => None }
  }
}
