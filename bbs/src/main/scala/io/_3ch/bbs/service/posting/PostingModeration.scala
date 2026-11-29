package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.ports.RuleStore
import io._3ch.bbs.domain.posting.moderation.{
  ModerationDecision, ModerationInput, ModerationRuleFile, ModerationRuleSource, ModerationService
}
import io._3ch.common.domain.posting.PostForm

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/** deny.cgi・ngwords.cgi を順に読み、拒否した時点で読み込みを止める */
object PostingModeration {

  /** 免除と Tor の判定ではファイルを読まない。読み込みに失敗したときは Future の失敗で返すが、既定の段階で免除される投稿者は失敗しても通す */
  def check(input: ModerationInput, store: RuleStore): Future[ModerationDecision] = {
    def load(file: ModerationRuleFile): Future[ModerationRuleSource] =
      if (!ModerationService.exemptWithoutRules(input)) store.load(file)
      else store.load(file).recover { case NonFatal(_) => ModerationRuleSource.Missing }
    def loop(files: List[ModerationRuleFile], form: PostForm): Future[ModerationDecision] = files match {
      case Nil          => Future.successful(ModerationDecision.Pass(form))
      case file :: rest => load(file).flatMap { source =>
          ModerationService.evaluate(input, form, source) match {
            case ModerationDecision.Pass(next) => loop(rest, next)
            case denied                        => Future.successful(denied)
          }
        }
    }
    ModerationService.beforeRules(input).fold(loop(ModerationRuleFile.values.toList, input.form))(Future.successful)
  }
}
