package io._3ch.bbs.service.posting.ports

import io._3ch.common.domain.posting.CapHandle

import scala.concurrent.Future

/** キャップの照合ポート */
trait CapStore {

  /**
   * 照合キーに対応するキャップを取得します
   *
   * @param key キャップの照合キー
   * @return キャップ（未登録の場合はNone）
   */
  def find(key: String): Future[Option[CapHandle]]
}
