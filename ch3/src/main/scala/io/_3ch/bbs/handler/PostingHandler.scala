package io._3ch.bbs.handler

import hx4s.annotation.route
import io._3ch.bbs.MonazillaRenderer
import io._3ch.bbs.di.PostingDependencies
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.middleware.PlainHttp
import io._3ch.bbs.service.posting.ports.PostingUserSource
import io._3ch.bbs.service.posting.{PostingActivity, PostingOutcome, PostingRequest, PostingService}
import io._3ch.bbs.views.PostingText
import io._3ch.bbs.views.monazilla.{PostingConfirmationView, PostingErrorView, PostingSuccessView}
import japgolly.scalajs.react.vdom.html_<^.VdomElement

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * bbs.cgiハンドラ
  *
  * リクエストを PostingRequest にしてサービスに渡し、結果を画面にする
  */
object PostingHandler {

  /** 確認画面であることを示すヘッダ */
  private val ConfirmationPhase = "X-Chx-Error" -> "0001 Confirmation phase;"

  /**
    * bbs.cgi
    *
    * 投稿を受け付け、結果の画面をフォームの文字コードで返します
    * 規制などによる拒否も画面で表現
    *
    * POST以外のメソッドも拒否の画面にする
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 投稿結果の画面 | 失敗 -> エラー)
    */
  @route("test/bbs.cgi")
  @route("test/bbs.cgi", "POST")
  @route("test/subbbs.cgi")
  @route("test/subbbs.cgi", "POST")
  @JSExportTopLevel("postingHandler", "server")
  def bbscgi(c: HonoContextFacade): js.Promise[Response] = handle(
    c.request,
    c.env,
    PostingDependencies.users(c.request, c.env),
    Some(PostingDependencies.activity(c.request, c.env)),
    PostingDependencies.runInBackground(c.executionCtx)
  )

  private[handler] def handle(
      request: Request,
      env: WorkerEnv,
      users: PostingUserSource,
      activity: Option[PostingActivity],
      runInBackground: Future[Unit] => Unit
  ): js.Promise[Response] = new PostingService(
    PostingDependencies.ports(env, users, runInBackground),
    Option(env.salt).filterNot(js.isUndefined).fold("")(String.valueOf),
    activity
  ).createPost(PostingRequest.from(request)).map(respond(_, PlainHttp.isPlain(request))).toJSPromise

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
