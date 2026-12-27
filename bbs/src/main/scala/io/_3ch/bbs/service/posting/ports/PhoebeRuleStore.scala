package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.moderation.PhoebeCapRules
import scala.concurrent.Future

/** Lvの上限ルールの取得ポート */
trait PhoebeRuleStore {

  /**
   * Lvの上限ルールを読み込みます
   *
   * @return 上限ルール（ない場合、読めない場合、書式が不正な場合は規則なし）
   */
  def load(): Future[PhoebeCapRules]
}

/** Lvの上限ルールの取得ポートの既定実装 */
object PhoebeRuleStore {

  /** 常に規則なしを返すポート */
  val empty: PhoebeRuleStore = () => Future.successful(PhoebeCapRules.empty)
}
