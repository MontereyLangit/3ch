package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.moderation.{ModerationRuleFile, ModerationRuleSource}

import scala.concurrent.Future

/**
  * 規制ルールストア
  */
trait RuleStore {

  /**
    * 規制ルールのファイルを読み込みます
    *
    * ストレージからの取得に失敗した場合はFutureの失敗
    *
    * @param file 対象のルールファイル
    * @return 読み込み結果（未配置と書式の不正を含む）
    */
  def load(file: ModerationRuleFile): Future[ModerationRuleSource]
}
