package io._3ch.bbs.service.posting.ports

import io._3ch.common.domain.posting.CapHandle

import scala.concurrent.Future

/**
  * キャップストア
  */
trait CapStore {

  /**
    * 照合キーに対応するキャップを取得します
    *
    * @param key キャップの照合キー
    * @return キャップ
    */
  def find(key: String): Future[Option[CapHandle]]
}
