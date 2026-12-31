package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.Request
import io._3ch.bbs.handler.auth.SessionCookie
import io._3ch.bbs.repository.impl.{AccountRepository, AuditLogRepository, PostActivityRepository}
import io._3ch.bbs.service.auth.SessionService
import io._3ch.bbs.service.posting.PostingActivity
import io._3ch.bbs.util.AuthCrypto
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/**
  * bbs.cgi専用の依存関係
  */
private[handler] object PostingDependencies {

  /**
    * 投稿の記録に使う PostingActivity を組み立てます
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @return PostingActivity
    */
  def activity(request: Request, env: WorkerEnv): PostingActivity = new PostingActivity(
    PostActivityRepository.findPostAudit(env),
    PostActivityRepository.recordPost(env),
    PostActivityRepository.findExp(env),
    AccountRepository.updateLv(env),
    PostActivityRepository.resetExp(env),
    log => AuditLogRepository.add(env)(log),
    auth =>
      (for {
        deps <- AuthDependencies.from(env)
        cookie <- SessionCookie.read(request)
      } yield SessionService.renew(deps.sessions).run(auth).map(_.flatMap { expires =>
        SessionCookie.issueForPosting(request, cookie, expires, deps.sessions.nowMillis())
      })).getOrElse(Future.successful(None)),
    () => AuthCrypto.randomId(),
    target => { js.Dynamic.global.console.error(s"posting_save_failed: $target"); () }
  )

  /**
    * 応答を返した後も続く処理にします
    *
    * 失敗しても投稿の結果は変えず、失敗したことだけを残す
    *
    * @param ctx Workersの実行コンテキスト
    * @param work 続ける処理
    */
  def runInBackground(ctx: ExecutionContext)(work: Future[Unit]): Unit = ctx.waitUntil(work.recover { case NonFatal(_) =>
    js.Dynamic.global.console.error("""{"event":"posting_background_failed"}""")
    ()
  }.toJSPromise)
}
