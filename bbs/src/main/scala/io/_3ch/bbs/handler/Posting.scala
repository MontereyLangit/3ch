package io._3ch.bbs.handler

import io._3ch.bbs.service.posting.{PostingOutcome, PostingPorts, PostingRequest, PostingService}
import io._3ch.bbs.service.posting.ports.{Clock, PostRateLog, Random}
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.hash.WebHasher
import io._3ch.bbs.rendering.MonazillaRenderer
import io._3ch.bbs.views.monazilla.{PostingErrorView, PostingSuccessView}
import japgolly.scalajs.react.vdom.html_<^.VdomElement
import io._3ch.bbs.repository.{ArchiveIndexRepository, BoardRepository, CapRepository, ModerationRuleRepository, ThreadRepository}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** bbs.cgi の書き込みを受け付ける。リクエストを PostingRequest にしてサービスに渡し、結果を画面にする */
object Posting {
  def entry(
      request: Request,
      env: WorkerEnv,
      resolveUser: PostingUserResolver.Resolver = PostingUserResolver.unresolved
  ): js.Promise[Response] = {
    val ports = PostingPorts(
      threads = ThreadRepository.store(env),
      settings = BoardRepository.settingsStore(env),
      rules = ModerationRuleRepository.store(env),
      caps = CapRepository.store(env),
      archive = ArchiveIndexRepository.store(env),
      users = () => resolveUser(request, env),
      hasher = WebHasher,
      clock = Clock.system,
      random = Random.system,
      rateLog = PostRateLog.console
    )
    new PostingService(ports, String.valueOf(env.salt)).post(PostingRequest.from(request)).map(respond).toJSPromise
  }

  private def respond(outcome: PostingOutcome): Response = {
    val context = outcome.context
    val charset = if (context.form.isSJIS) "Shift_JIS" else "UTF-8"
    val result = outcome match {
      case PostingOutcome.Rejected(_, _, _) => Nil
      case _                                => Seq("x-threadkey" -> context.form.key, "x-resnum" -> context.number.toString)
    }
    MonazillaRenderer.respond(view(outcome, charset), encoding = charset, extra = outcome.headers ++ result)
  }

  /** 投稿処理の結果を画面にする。拒否ならその時点のフォームとホストを出す */
  private def view(outcome: PostingOutcome, charset: String): VdomElement = outcome match {
    case PostingOutcome.Rejected(error, context, _) =>
      PostingErrorView(context.form, context.identity.host, PostingText.message(error), charset)
    case done => PostingSuccessView(done.context.form, charset)
  }
}
