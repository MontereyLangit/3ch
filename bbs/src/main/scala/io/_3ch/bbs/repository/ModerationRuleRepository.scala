package io._3ch.bbs.repository

import io._3ch.bbs.service.posting.ports.RuleStore
import io._3ch.bbs.domain.posting.moderation.{ModerationRuleFile, ModerationRuleSet, ModerationRuleSource}
import io._3ch.bbs.external.cloudflare.WorkerEnv

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 規制ルールリポジトリ
  */
object ModerationRuleRepository {

  /**
    * R2から規制ルールのファイルを読み込みます
    *
    * R2からの取得に失敗した場合はFutureの失敗
    * 本文を読めない場合と書式が不正な場合はBroken、ファイルがない場合はMissingを返す
    *
    * @param file 対象のルールファイル
    * @param e Workersの実行環境
    * @return 読み込み結果
    */
  def load(file: ModerationRuleFile, e: WorkerEnv): Future[ModerationRuleSource] =
    e.ch3www.get(file.path).toFuture.flatMap { obj =>
      if (obj == null) Future.successful(ModerationRuleSource.Missing)
      else obj.text().toFuture.map { text =>
        ModerationRuleSet.parse(text).fold(_ => ModerationRuleSource.Broken, ModerationRuleSource.Loaded(_))
      }.recover { case _ => ModerationRuleSource.Broken }
    }

  /**
    * 投稿処理で使う規制ルールストアを生成します
    *
    * @param e Workersの実行環境
    * @return 規制ルールストア
    */
  def store(e: WorkerEnv): RuleStore = file => load(file, e)
}
