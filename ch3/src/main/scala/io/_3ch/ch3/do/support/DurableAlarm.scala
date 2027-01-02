package io._3ch.ch3.`do`.support

import io._3ch.ch3.external.cloudflare.DurableObjectState

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Durable Object のアラームの設定 */
object DurableAlarm {

  /**
    * 次の期限が設定済みのアラームより早ければ、アラームをその時刻に設定します
    *
    * 期限が無ければ何もしない
    *
    * @param state Durable Objectの状態
    * @param next 次の期限（Unixミリ秒）
    */
  def schedule(state: DurableObjectState, next: Option[Long]): Future[Unit] = next.fold(Future.unit) { time =>
    state.storage.getAlarm().toFuture.flatMap {
      case scheduled: Double if scheduled <= time.toDouble => Future.unit
      case _                                               => state.storage.setAlarm(time.toDouble).toFuture
    }
  }
}
