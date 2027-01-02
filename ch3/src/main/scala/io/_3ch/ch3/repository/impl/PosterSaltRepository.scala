package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.web.GlobalCrypto

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.typedarray.Uint8Array

/**
  * IDと識別子に使うソルトのリポジトリ
  *
  * キャップと同じKVに置く。キャップのキーはハッシュなので、コロンを含むキーとは重ならない
  */
object PosterSaltRepository {

  /**
    * 月ごとのソルトを取得します
    *
    * まだ無ければ生成して保存する
    * KVは結果整合のため、月の最初の書き込みが重なると、反映されるまで別のソルトになることがある
    *
    * @param env Workersの実行環境
    * @param month 年月（yyyy-MM）
    * @return ソルト
    */
  def resolve(env: WorkerEnv)(month: String): Future[String] = {
    val key = s"poster_salt:$month"
    env.CAP.get(key).toFuture.flatMap { stored =>
      Option(stored).flatMap(_.toOption).filter(_.nonEmpty).fold {
        val salt = GlobalCrypto.getRandomValues(new Uint8Array(32)).toSeq.map(byte => f"$byte%02x").mkString
        env.CAP.put(key, salt).toFuture.map(_ => salt)
      }(Future.successful)
    }
  }
}
