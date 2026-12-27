package io._3ch.bbs.service.posting.ports

import io._3ch.common.domain.{BbsSettings, BoardId}

import scala.concurrent.Future

/** 板設定の取得ポート */
trait SettingsStore {

  /**
   * 板設定を取得します
   *
   * @param board 板ID
   * @return 板設定（SETTING.TXTがない場合は既定の設定）
   */
  def boardSettings(board: BoardId): Future[BbsSettings]
}
