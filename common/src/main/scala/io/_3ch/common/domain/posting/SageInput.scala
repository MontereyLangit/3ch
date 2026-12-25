package io._3ch.common.domain.posting

import io._3ch.common.domain.BbsSettings
import io._3ch.common.domain.posting.command.ThreadSettingRegistry

/**
  * Thread DO がロックの中で sage を判定するための、投稿処理が決めた値。
  * roll は実況の判定に使う 0 以上 1 未満の乱数、boardForceSage と boardLive は板設定の値
  */
final case class SageInput(
    mailSage: Boolean,
    unixtime: String,
    roll: Double,
    boardForceSage: Option[String],
    boardLive: Option[String]
) {

  /** 保存済みのスレ設定（その投稿のコマンドを当てる前）と、確定したレス番号から判定する */
  def sage(number: Int, key: String, thread: BbsSettings): Boolean = SageRule.sage(
    number,
    mailSage,
    key,
    unixtime,
    ThreadSettingRegistry.forceSageSeconds(boardForceSage, thread.get("BBS_FORCE_SAGE")),
    ThreadSettingRegistry.live(boardLive, thread.get("BBS_LIVE")),
    roll
  )
}
