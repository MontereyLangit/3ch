package io._3ch.bbs

import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Request, Response, ResponseInit}
import io._3ch.bbs.components.layout.Layout
import japgolly.scalajs.react.facade.React

import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel

object Main {

  /**
   * HonoX の renderer 向けに HTML ドキュメント全体を組み立てます
   *
   * @param children body に置く子要素
   * @param title ページタイトル（未指定なら title 要素なし）
   * @param clientScriptSrc クライアント JS の URL
   * @param authModal 認証モーダルを置くかどうか（未指定なら置かない）
   * @return html 要素
   */
  @JSExportTopLevel("renderLayout", "server")
  def renderLayout(
      children: js.Any,
      title: js.UndefOr[String],
      clientScriptSrc: String,
      authModal: js.UndefOr[Boolean] = js.undefined
  ): React.Element =
    Layout.render(children, title, clientScriptSrc, authModal.getOrElse(false))

  @JSExportTopLevel("admin", "server")
  def admin(request: Request, env: WorkerEnv): js.Promise[Response] = handler.AdminHandler.handle(request, env)

  private def publicFetch(request: Request, env: WorkerEnv, ctx: ExecutionContext): js.Promise[Response] =
    handler.PublicRoutes.fetch(request, env, ctx)

  @JSExportTopLevel("publicHandler", "server")
  def publicHandler(c: HonoContextFacade): js.Promise[Response] = publicFetch(c.request, c.env, c.executionCtx)

  /** 本文と状態を保ったまま応答を複製し、変更できるヘッダーに Client Hints を付ける */
  @JSExportTopLevel("acceptClientHints", "server")
  def acceptClientHints(response: Response): Response = {
    val init = new ResponseInit {}
    init.status = response.status
    init.statusText = response.statusText
    init.headers = response.headers
    val copy = new Response(response.body, init)
    copy.headers.set(
      "Accept-CH",
      "Sec-CH-UA-Platform, Sec-CH-UA-Platform-Version, Sec-CH-UA-Model, Sec-CH-UA-Arch, Sec-CH-UA-Mobile, Sec-CH-UA-Full-Version-List"
    )
    copy
  }

  /** 認証と本人向け操作の API を受け付ける */
  @JSExportTopLevel("authApi", "server")
  def authApi(request: Request, env: WorkerEnv): js.Promise[Response] = handler.auth.AuthHandler.handle(request, env)
}
