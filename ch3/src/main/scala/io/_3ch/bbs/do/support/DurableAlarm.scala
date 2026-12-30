package io._3ch.bbs.durable.support

import io._3ch.bbs.external.cloudflare.DurableObjectState

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Durable Object のアラームの設定 */
object DurableAlarm {

  /** 次の期限が設定済みのアラームより早ければ、アラームをその時刻に設定する。期限が無ければ何もしない */
  def schedule(state: DurableObjectState, next: Option[Long]): Future[Unit] = next.fold(Future.unit) { time =>
    state.storage.getAlarm().toFuture.flatMap {
      case scheduled: Double if scheduled <= time.toDouble => Future.unit
      case _                                               => state.storage.setAlarm(time.toDouble).toFuture
    }
  }
}
