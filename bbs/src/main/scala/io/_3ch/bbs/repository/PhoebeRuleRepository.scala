package io._3ch.bbs.repository

import io._3ch.bbs.service.posting.ports.PhoebeRuleStore
import io._3ch.bbs.domain.posting.moderation.PhoebeCapRules
import io._3ch.bbs.external.cloudflare.WorkerEnv
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

/** Lvの上限ルールリポジトリ */
object PhoebeRuleRepository {

  /**
   * R2のphoebe.cgiからLvの上限ルールを読み込みます
   *
   * 投稿を止めないため、ファイルがない場合と読み込めない場合は規則なしとして処理
   * 書式が不正な場合は警告ログを出力し、規則なしとして処理
   *
   * @param env Workersの実行環境
   * @return 上限ルール
   */
  def load(env: WorkerEnv): Future[PhoebeCapRules] =
    Future.unit.flatMap(_ => env.ch3www.get("phoebe.cgi").toFuture).flatMap { value =>
      if (value == null) Future.successful(PhoebeCapRules.empty)
      else value.text().toFuture.map(text =>
        PhoebeCapRules.parse(text).fold(
          error => {
            js.Dynamic.global.console.warn(s"phoebe.cgi is broken at line ${error.line}")
            PhoebeCapRules.empty
          },
          identity
        )
      )
    }.recover { case NonFatal(_) => PhoebeCapRules.empty }

  /**
   * 投稿処理で使うLvの上限ルールの取得ポートを生成します
   *
   * @param env Workersの実行環境
   * @return Lvの上限ルールの取得ポート
   */
  def store(env: WorkerEnv): PhoebeRuleStore = () => load(env)
}
