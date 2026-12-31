package io._3ch.bbs.handler

import io._3ch.bbs.service.posting.ports.PostingUserSource
import io._3ch.bbs.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.bbs.service.BoardService
import io._3ch.bbs.service.posting.{PostingOutcome, PostingPorts, PostingRequest, PostingService, ReplyThreadService, ThreadWriteService}
import io._3ch.bbs.service.posting.ports.{ArchiveIndexStore, Clock, PostRateLog, Random}
import cats.instances.future.*
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.util.WebHasher
import io._3ch.bbs.MonazillaRenderer
import io._3ch.bbs.views.monazilla.{IdentityDisclosureView, PostingErrorView, PostingSuccessView}
import japgolly.scalajs.react.vdom.html_<^.VdomElement
import io._3ch.bbs.repository.impl.{ArchiveIndexRepository, CapRepository, DailySaltRepository, ModerationRuleRepository}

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

  /**
    * bbs.cgi
    *
    * 投稿を受け付け、結果の画面をフォームの文字コードで返します
    * 規制などによる拒否も画面で表現
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @return Promise(成功 -> 投稿結果の画面 | 失敗 -> エラー)
    */
  def bbscgi(request: Request, env: WorkerEnv): js.Promise[Response] =
    handle(request, env, PostingUserResolver.live(request, env), Some(PostingDependencies.activity(request, env)))

  private[handler] def handle(
      request: Request,
      env: WorkerEnv,
      users: PostingUserSource,
      activity: Option[io._3ch.bbs.service.posting.PostingActivity]
  ): js.Promise[Response] = {
    val replyThread = ReplyThreadService.find(ServiceDependencies.replyThread(env))
    val ports = PostingPorts(
      boardSettings = BoardService.board(ServiceDependencies.board(env)).map(_.settingTxt).run,
      findThread = (board, key) => replyThread.run((board, key)),
      changeSettings = io._3ch.bbs.repository.impl.ThreadRepository.compareSettings(env),
      appendToFirstPost = io._3ch.bbs.repository.impl.PostRepository.appendToFirstPost(env),
      writeThread = ThreadWriteService.write(ServiceDependencies.threadWrite(env)).run,
      rules = ModerationRuleRepository.read(env)(_),
      caps = CapRepository.find(env)(_),
      archive = archive(env),
      users = users,
      dailySalt = DailySaltRepository.resolve(env),
      hasher = WebHasher,
      clock = Clock.system,
      random = Random.system,
      rateLog = PostRateLog.console
    )
    new PostingService(
      ports,
      Option(env.salt).filterNot(js.isUndefined).fold("")(String.valueOf),
      activity
    ).createPost(PostingRequest.from(request)).map(respond).toJSPromise
  }

  private def archive(env: WorkerEnv): ArchiveIndexStore = new ArchiveIndexStore {
    def read(file: ArchiveIndexFile): Future[Option[StoredIndex]] = ArchiveIndexRepository.find(env)(file)
    def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] =
      ArchiveIndexRepository.save(env)(file, value, etag)
    def readHeadline(): Future[Option[StoredIndex]] = ArchiveIndexRepository.findHeadline(env)()
    def writeHeadline(value: String, etag: Option[String]): Future[Unit] = ArchiveIndexRepository.saveHeadline(env)(value, etag)
  }

  private def respond(outcome: PostingOutcome): Response = {
    val context = outcome.context
    val charset = if (context.form.isSJIS) "Shift_JIS" else "UTF-8"
    val result = outcome match {
      case PostingOutcome.Rejected(_, _, _) | PostingOutcome.Confirmation(_, _, _) | PostingOutcome.Disclosure(_, _) => Nil
      case _ => Seq("x-threadkey" -> context.form.key, "x-resnum" -> context.number.toString)
    }
    MonazillaRenderer.respond(view(outcome, charset), encoding = charset, extra = outcome.headers ++ result)
  }

  /**
    * 投稿処理の結果を画面にします
    *
    * 拒否ならその時点のフォームとホストを出す
    *
    * @param outcome 投稿処理の結果
    * @param charset 応答の文字コード名
    * @return 画面
    */
  private def view(outcome: PostingOutcome, charset: String): VdomElement = outcome match {
    case PostingOutcome.Confirmation(proof, _, _) =>
      io._3ch.bbs.views.monazilla.PostingConfirmationView(proof, charset)
    case PostingOutcome.Disclosure(_, _)            => IdentityDisclosureView(charset)
    case PostingOutcome.Rejected(error, context, _) =>
      PostingErrorView(context.form, context.identity.host, PostingText.message(error), charset)
    case done => PostingSuccessView(done.context.form, charset)
  }
}
