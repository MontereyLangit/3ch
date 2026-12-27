package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.moderation.PhoebeCapRules
import scala.concurrent.Future

/**
  * PHOEBEのLv上限ルールストア
  */
trait PhoebeRuleStore {

  /**
    * Lv上限ルールを読み込みます
    *
    * ルールがない場合、読めない場合、書式が不正な場合は規則なしとして扱う
    *
    * @return Lv上限ルール
    */
  def load(): Future[PhoebeCapRules]
}

/**
  * PHOEBEのLv上限ルールストアの既定実装
  */
object PhoebeRuleStore {

  /** 常に規則なしを返すストア */
  val empty: PhoebeRuleStore = () => Future.successful(PhoebeCapRules.empty)
}
