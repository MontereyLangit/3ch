package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.service.posting.ports.PostingUserSource
import io._3ch.bbs.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.bbs.model.posting.moderation.ThreadModeration
import io._3ch.bbs.service.{BoardService, ThreadAdminService}
import io._3ch.bbs.service.posting.{PostingOutcome, PostingPorts, PostingRequest, PostingService, ReplyThreadService, ThreadWriteService}
import io._3ch.bbs.service.posting.ports.{ArchiveIndexStore, Clock, PostRateLog, Random}
import cats.instances.future.*
import io._3ch.bbs.{FederationDependencies, ServiceDependencies}
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.util.WebHasher
import io._3ch.bbs.MonazillaRenderer
import io._3ch.bbs.views.monazilla.{PostingConfirmationView, PostingErrorView, PostingSuccessView}
import japgolly.scalajs.react.vdom.html_<^.VdomElement
import io._3ch.bbs.repository.impl.{ArchiveIndexRepository, CapRepository, ModerationRuleRepository, PosterSaltRepository}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * bbs.cgiハンドラ
  *
  * リクエストを PostingRequest にしてサービスに渡し、結果を画面にする
  */
object Posting {

  /** 確認画面であることを示すヘッダ */
  private val ConfirmationPhase = "X-Chx-Error" -> "0001 Confirmation phase;"

  /**
    * bbs.cgi
    *
    * 投稿を受け付け、結果の画面をフォームの文字コードで返します
    * 規制などによる拒否も画面で表現
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @param ctx Workersの実行コンテキスト
    * @return Promise(成功 -> 投稿結果の画面 | 失敗 -> エラー)
    */
  def bbscgi(request: Request, env: WorkerEnv, ctx: ExecutionContext): js.Promise[Response] =
    handle(
      request,
      env,
      PostingUserResolver.live(request, env),
      Some(PostingDependencies.activity(request, env)),
      PostingDependencies.runInBackground(ctx)
    )

  private[handler] def handle(
      request: Request,
      env: WorkerEnv,
      users: PostingUserSource,
      activity: Option[io._3ch.bbs.service.posting.PostingActivity],
      runInBackground: Future[Unit] => Unit
  ): js.Promise[Response] = {
    val replyThread = ReplyThreadService.find(ServiceDependencies.replyThread(env))
    val ports = PostingPorts(
      boardSettings = BoardService.board(ServiceDependencies.board(env)).map(_.settingTxt).run,
      findThread = (board, key) => replyThread.run((board, key)),
      changeSettings = io._3ch.bbs.repository.impl.ThreadRepository.compareSettings(env),
      appendToFirstPost = io._3ch.bbs.repository.impl.PostRepository.appendToFirstPost(env),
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
      archive = archive(env),
      users = users,
      generatedSalt = PosterSaltRepository.resolve(env),
      hasher = WebHasher,
      clock = Clock.system,
      random = Random.system,
      rateLog = PostRateLog.console
    )
    new PostingService(
      ports,
      Option(env.salt).filterNot(js.isUndefined).fold("")(String.valueOf),
      activity
    ).createPost(PostingRequest.from(request)).map(respond(_, PlainHttp.isPlain(request))).toJSPromise
  }

  private def archive(env: WorkerEnv): ArchiveIndexStore = new ArchiveIndexStore {
    def read(file: ArchiveIndexFile): Future[Option[StoredIndex]] = ArchiveIndexRepository.find(env)(file)
    def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] =
      ArchiveIndexRepository.save(env)(file, value, etag)
    def readHeadline(): Future[Option[StoredIndex]] = ArchiveIndexRepository.findHeadline(env)()
    def writeHeadline(value: String, etag: Option[String]): Future[Unit] = ArchiveIndexRepository.saveHeadline(env)(value, etag)
  }

  private def respond(outcome: PostingOutcome, plainHttp: Boolean): Response = {
    val context = outcome.context
    val charset = if (context.form.isSJIS) "Shift_JIS" else "UTF-8"
    def page(view: VdomElement, extra: Seq[(String, String)]): Response =
      MonazillaRenderer.respond(view, encoding = charset, extra = outcome.headers ++ extra)
    outcome match {
      case PostingOutcome.Confirmation(_, _) =>
        val html = PostingConfirmationView(context.form, charset, plainHttp)
        MonazillaRenderer.respondHtml(html, encoding = charset, extra = outcome.headers :+ ConfirmationPhase)
      // 拒否ならその時点のフォームとホストを出す
      case PostingOutcome.Rejected(error, _, _) =>
        page(PostingErrorView(context.form, context.identity.host, PostingText.message(error), charset), Nil)
      case _ =>
        page(PostingSuccessView(context.form, charset), Seq("x-threadkey" -> context.form.key, "x-resnum" -> context.number.toString))
    }
  }
}
