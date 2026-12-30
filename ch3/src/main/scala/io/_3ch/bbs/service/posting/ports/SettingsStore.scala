package io._3ch.bbs.service.posting.ports

import io._3ch.common.domain.{BbsSettings, BoardId}

import scala.concurrent.Future

/**
  * 板設定ストア
  */
trait SettingsStore {

  /**
    * 板設定を取得します
    *
    * SETTING.TXTがない場合は既定の設定を使用
    *
    * @param board 板ID
    * @return 板設定
    */
  def readBoardSettings(board: BoardId): Future[BbsSettings]
}
