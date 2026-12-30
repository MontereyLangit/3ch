package io._3ch.bbs.repository

import io._3ch.bbs.service.posting.ports.CapStore
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.common.domain.posting.CapHandle

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * キャップリポジトリ
  */
object CapRepository {

  /**
    * 照合キーに対応するキャップを取得します
    *
    * 表示名が空の場合は未登録として扱う
    *
    * @param key キャップの照合キー
    * @param env Workersの実行環境
    * @return キャップ
    */
  def get(key: String, env: WorkerEnv): Future[Option[CapHandle]] = env.CAP.get(key).toFuture.map { value =>
    if (value == null || js.isUndefined(value)) None else CapHandle.fromStored(value.asInstanceOf[String])
  }

  /**
    * 投稿処理で使うキャップストアを生成します
    *
    * @param e Workersの実行環境
    * @return キャップストア
    */
  def store(e: WorkerEnv): CapStore = key => get(key, e)
}
