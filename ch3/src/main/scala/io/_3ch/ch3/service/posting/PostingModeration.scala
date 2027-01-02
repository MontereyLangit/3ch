package io._3ch.ch3.service.posting

import io._3ch.ch3.service.posting.ports.RuleStore
import io._3ch.ch3.model.posting.moderation.{
  ModerationDecision, ModerationInput, ModerationRuleFile, ModerationRuleSource, ModerationService
}
import io._3ch.ch3.common.model.posting.PostForm

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 投稿の規制判定サービス
  */
object PostingModeration {

  /**
    * 規制ルールに基づいて投稿の可否を判定します
    *
    * deny.cgi、ngwords.cgiの順に評価し、拒否した時点で以降の読み込みを中止
    * ルールによらず結果が決まる投稿ではファイルを読み込まない
    * 読み込みに失敗した場合はFutureの失敗
    * 既定の回避レベルで免除される投稿者は、読み込みに失敗しても通過
    *
    * @param input 判定対象の投稿と投稿者の情報
    * @param store 規制ルールの読み込み先
    * @return 規制の判定結果（名前と本文の加工を反映したフォームを含む）
    */
  def check(input: ModerationInput, store: RuleStore): Future[ModerationDecision] = {
    def readRules(file: ModerationRuleFile): Future[ModerationRuleSource] =
      if (!ModerationService.exemptWithoutRules(input)) store.read(file)
      else store.read(file).recover { case NonFatal(_) => ModerationRuleSource.Missing }
    def loop(files: List[ModerationRuleFile], form: PostForm): Future[ModerationDecision] = files match {
      case Nil          => Future.successful(ModerationDecision.Pass(form))
      case file :: rest => readRules(file).flatMap { source =>
          ModerationService.evaluate(input, form, source) match {
            case ModerationDecision.Pass(next) => loop(rest, next)
            case denied                        => Future.successful(denied)
          }
        }
    }
    ModerationService.beforeRules(input).fold(loop(ModerationRuleFile.values.toList, input.form))(Future.successful)
  }
}
