package io._3ch.ch3.di

import cats.instances.future.*
import hx4s.hono.ExecutionContext
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.web.{Request, URL}
import io._3ch.ch3.middleware.SessionCookie
import io._3ch.ch3.model.posting.moderation.ThreadModeration
import io._3ch.ch3.repository.impl.{
  AccountRepository, AuditLogRepository, CapRepository, ModerationRuleRepository, PostActivityRepository, PostRepository,
  PosterSaltRepository, PostingBanRepository, ThreadRepository
}
import io._3ch.ch3.service.auth.SessionService
import io._3ch.ch3.service.posting.ports.{Clock, PostRateLog, PostingUserSource, Random}
import io._3ch.ch3.service.posting.{PostingActivity, PostingPorts, PostingUserService, ReplyThreadService, ThreadWriteService}
import io._3ch.ch3.service.{BoardService, ThreadAdminService}
import io._3ch.ch3.util.{AuthCrypto, WebHasher}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/**
  * bbs.cgi専用の依存関係
  */
private[ch3] object PostingDependencies {

  /**
    * 投稿の処理で使うポートを組み立てます
    *
    * @param env Workersの実行環境
    * @param users 投稿者の認証
    * @param runInBackground 応答を返した後も続く処理にする関数
    * @return ポート
    */
  def ports(env: WorkerEnv, users: PostingUserSource, runInBackground: Future[Unit] => Unit): PostingPorts = {
    val replyThread = ReplyThreadService.find(ServiceDependencies.replyThread(env))
    PostingPorts(
      boardSettings = BoardService.board(ServiceDependencies.board(env)).map(_.settingTxt).run,
      findThread = (board, key) => replyThread.run((board, key)),
      changeSettings = ThreadRepository.compareSettings(env),
      appendToFirstPost = PostRepository.appendToFirstPost(env),
      stopThread = (board, key, stop) =>
        ThreadAdminService.moderate(ServiceDependencies.threadAdmin(env)).run(ThreadAdminService.ModerationInput(
          board,
          key,
          if (stop) ThreadModeration.Stop else ThreadModeration.Resume
        )).map(_ => ()),
      writeThread = ThreadWriteService.write(ServiceDependencies.threadWrite(env, runInBackground)).run,
      publish = FederationDependencies.publish(env),
      rules = ModerationRuleRepository.read(env)(_),
      caps = CapRepository.find(env)(_),
      archive = ServiceDependencies.archiveStore(env),
      users = users,
      generatedSalt = PosterSaltRepository.resolve(env),
      hasher = WebHasher,
      clock = Clock.system,
      random = Random.system,
      rateLog = PostRateLog.console
    )
  }

  /**
    * 投稿者の認証を組み立てます
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @return 投稿者の認証（認証を使えない環境では常に拒否）
    */
  def users(request: Request, env: WorkerEnv): PostingUserSource = PostingUserService.source(
    AuthDependencies.from(env).map { auth =>
      PostingUserService.Dependencies(
        posting = auth.posting,
        clientTokens = auth.clientTokens,
        listBans = PostingBanRepository.expiries(env, auth.crypto, _, _),
        issueCookie = SessionCookie.issueForPosting(request, _, _, auth.sessions.nowMillis()),
        nowMillis = auth.sessions.nowMillis
      )
    },
    PostingUserService.Connection(
      client = SessionCookie.client(request),
      cookie = SessionCookie.read(request),
      canIssueCookie = SessionCookie.canIssueForPosting(request),
      origin = Option(request.headers.get("Origin")),
      ownOrigin = new URL(request.url).origin
    )
  )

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
