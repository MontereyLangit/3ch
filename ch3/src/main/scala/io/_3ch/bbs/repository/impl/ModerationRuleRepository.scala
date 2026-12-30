package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.posting.moderation.{ModerationRuleFile, ModerationRuleSet, ModerationRuleSource}
import io._3ch.bbs.external.cloudflare.WorkerEnv

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 規制ルールのリポジトリ
  *
  * R2に置く
  */
object ModerationRuleRepository {

  /**
    * 規制ルールのファイルを読み込みます
    *
    * R2からの取得に失敗した場合はFutureの失敗
    * 本文を読めない場合と書式が不正な場合はBroken、ファイルがない場合はMissingを返す
    *
    * @param env Workersの実行環境
    * @param file 対象のルールファイル
    * @return 読み込み結果
    */
  def read(env: WorkerEnv)(file: ModerationRuleFile): Future[ModerationRuleSource] = env.ch3www.get(file.path).toFuture.flatMap { obj =>
    if (obj == null) Future.successful(ModerationRuleSource.Missing)
    else obj.text().toFuture.map { text =>
      ModerationRuleSet.parse(text).fold(_ => ModerationRuleSource.Broken, ModerationRuleSource.Loaded(_))
    }.recover { case _ => ModerationRuleSource.Broken }
  }
}
