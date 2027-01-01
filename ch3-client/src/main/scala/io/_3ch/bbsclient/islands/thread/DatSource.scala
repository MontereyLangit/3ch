package io._3ch.bbsclient.islands.thread

import io._3ch.bbsclient.islands.ThreadListIsland
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.ArrayBuffer

/**
  * datの取得
  *
  * 2回目以降はRangeで差分を取得する
  */
private[islands] object DatSource {

  /**
    * 取得済みの dat
    *
    * @param rows レス
    * @param size バイト数
    */
  final case class Dat(rows: ThreadRows, size: Int)

  /**
    * dat を読みます
    *
    * 既存の行が変わったスレと、手元の dat より短くなったスレは、全体を読み直す
    *
    * @param path dat のパス
    * @param previous 前回までに取得した dat
    * @param signal 中止の合図
    * @return 取得後の dat。取得できなければ失敗
    */
  def read(path: String, previous: Option[Dat], signal: js.UndefOr[dom.AbortSignal] = js.undefined): Future[Dat] = {
    val init = new dom.RequestInit {}
    init.cache = dom.RequestCache.`no-store`
    signal.foreach(value => init.signal = value)
    // 最後の改行から求めると、増えていないときも成功の応答になる
    previous.foreach(dat => init.headers = js.Dictionary("Range" -> s"bytes=${dat.size - 1}-"))
    Future.delegate(dom.fetch(path, init).toFuture).flatMap { response =>
      previous match {
        case Some(dat) if response.status == 206 => response.arrayBuffer().toFuture.map(append(dat, _))
        case Some(_) if response.status == 416   => read(path, None, signal)
        case _ if response.ok                    =>
          response.arrayBuffer().toFuture.map(data => Dat(ThreadRows.parse(ThreadListIsland.decodeShiftJis(data)), data.byteLength))
        case _ => Future.failed(js.JavaScriptException(s"HTTP ${response.status}"))
      }
    }
  }

  private def append(dat: Dat, data: ArrayBuffer): Dat =
    if data.byteLength <= 1 then dat
    else {
      val next = dat.rows.rows.lastOption.fold(1)(_.number + 1)
      Dat(dat.rows ++ ThreadRows.parse(ThreadListIsland.decodeShiftJis(data.slice(1)), next), dat.size + data.byteLength - 1)
    }
}
