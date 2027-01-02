package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.common.model.posting.CapHandle

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * キャップのリポジトリ
  *
  * KVに置く
  */
object CapRepository {

  /**
    * 照合キーに対応するキャップを取得します
    *
    * 表示名が空の場合は未登録として扱う
    *
    * @param env Workersの実行環境
    * @param key キャップの照合キー
    * @return キャップ
    */
  def find(env: WorkerEnv)(key: String): Future[Option[CapHandle]] = env.CAP.get(key).toFuture.map { value =>
    if (value == null || js.isUndefined(value)) None else CapHandle.fromStored(value.asInstanceOf[String])
  }
}
