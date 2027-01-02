package io._3ch.bbsclient.api

import io._3ch.ch3.common.model.{BbsSubjects, BoardId}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * subject.txtの取得
  */
private[bbsclient] object SubjectSource {

  /**
    * 板のスレ一覧を取得します
    *
    * @param bbs 板ID
    * @param signal 中止の合図
    * @return スレ一覧（取得できない場合は失敗）
    */
  def read(bbs: BoardId, signal: dom.AbortSignal): Future[BbsSubjects] = {
    val init = new dom.RequestInit {}
    init.cache = dom.RequestCache.`no-store`
    init.credentials = dom.RequestCredentials.`same-origin`
    init.signal = signal
    Future.delegate(dom.fetch(s"/${bbs.value}/subject.txt", init).toFuture).flatMap { response =>
      if !response.ok then Future.failed(new RuntimeException(s"HTTP ${response.status}"))
      else response.arrayBuffer().toFuture.map(data => BbsSubjects.create(ShiftJis.decode(data)))
    }
  }
}
