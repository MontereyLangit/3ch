package io._3ch.bbsclient.api

import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.common.model.{MenuThread, MenuThreads}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板一覧画面のAPI
  */
private[bbsclient] object MenuApi {

  /**
    * 右サイドバーのスレッドを取得します
    *
    * 通信の失敗や中断、JSONの解析失敗時はNone
    *
    * @param signal 中断用のシグナル
    * @return 勢い順と更新順のスレッド一覧
    */
  def fetchThreads(signal: dom.AbortSignal): Future[Option[MenuThreads]] = fetchJson("/api/threads/", signal).map(_.map { body =>
    def read(name: String): List[MenuThread] = body.children(name).toList.map(thread =>
      MenuThread(
        thread.text("url").getOrElse(""),
        thread.text("title").getOrElse(""),
        thread.number("count").getOrElse(0d).toInt,
        thread.number("postedAt").getOrElse(0d)
      )
    )
    MenuThreads(read("trending"), read("recent"))
  })

  private def fetchJson(path: String, abort: dom.AbortSignal): Future[Option[JsonObject]] = {
    val init = new dom.RequestInit {}
    init.signal = abort
    dom.fetch(path, init).toFuture.flatMap { response =>
      if (response.ok) response.text().toFuture.map(JsonObject.parse) else Future.successful(None)
    }.recover { case _ => None }
  }
}
