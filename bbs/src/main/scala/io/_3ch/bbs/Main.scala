package io._3ch.bbs

import hx4s.annotation.route
import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Request, Response, ResponseInit}
import io._3ch.bbs.handler.{BoardHandler, RendererShell}
import io._3ch.bbs.handler.monazilla.{ArchiveHandler, BbsMenuHandler, BoardFileHandler, DatHandler, SubjectHandler}
import io._3ch.bbs.util.SjisEncoding
import japgolly.scalajs.react.facade.React

import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.typedarray.Uint8Array

object Main {

  /** HonoX の renderer から HTML ドキュメント全体を組み立てる */
  @JSExportTopLevel("renderShell", "server")
  def renderShell(
      children: js.Any,
      title: js.UndefOr[String],
      clientScriptSrc: String,
      authModal: js.UndefOr[Boolean] = js.undefined
  ): React.Element =
    RendererShell.render(children, title, clientScriptSrc, authModal.getOrElse(false))

  @JSExportTopLevel("admin", "server")
  def admin(request: Request, env: WorkerEnv): js.Promise[Response] = handler.AdminHandler.handle(request, env)

  // noinspection ScalaWeakerAccess
  @JSExportTopLevel("publicFetch", "server")
  def publicFetch(request: Request, env: WorkerEnv, ctx: ExecutionContext): js.Promise[Response] =
    handler.PublicRoutes.fetch(request, env, ctx)

  @JSExportTopLevel("publicHandler", "server")
  def publicHandler(c: HonoContextFacade): js.Promise[Response] = publicFetch(c.request, c.env, c.executionCtx)

  @JSExportTopLevel("bbs_entry", "server")
  def bbsEntry(request: Request, env: WorkerEnv): js.Promise[Response] = handler.Posting.entry(request, env)

  @JSExportTopLevel("settingTxtDefault", "server")
  val settingTxtDefault: String = handler.PostingText.settingTxtDefault

  @route("[bbs]/index")
  @JSExportTopLevel("boardIndexHandler", "server")
  def boardIndexHandler(c: js.Any): js.Promise[Response] =
    BoardHandler.index(c.asInstanceOf[HonoContextFacade])

  /** BBSMENU（Web と専ブラ共用） */
  @route("bbsmenu.html")
  @JSExportTopLevel("bbsMenuHandler", "server")
  def bbsMenuHandler(c: HonoContextFacade): js.Promise[Response] = BbsMenuHandler.handle(c)

  /** 全板の新着一覧 */
  @route("headline/subject.txt")
  @JSExportTopLevel("headlineSubjectHandler", "server")
  def headlineSubjectHandler(c: HonoContextFacade): js.Promise[Response] = SubjectHandler.headline(c)

  /** 板のスレ一覧 */
  @route("[bbs]/subject.txt")
  @JSExportTopLevel("boardSubjectHandler", "server")
  def boardSubjectHandler(c: HonoContextFacade): js.Promise[Response] = SubjectHandler.board(c)

  /** スレの dat（`{key}.dat`） */
  @route("[bbs]/dat/[file]")
  @JSExportTopLevel("datHandler", "server")
  def datHandler(c: HonoContextFacade): js.Promise[Response] = DatHandler.handle(c)

  /** 過去ログの年の一覧 */
  @route("[bbs]/kako/subject.txt")
  @JSExportTopLevel("archiveYearsHandler", "server")
  def archiveYearsHandler(c: HonoContextFacade): js.Promise[Response] = ArchiveHandler.years(c)

  /** 年ごとの過去ログ一覧 */
  @route("[bbs]/kako/[year]/subject.txt")
  @JSExportTopLevel("archiveYearHandler", "server")
  def archiveYearHandler(c: HonoContextFacade): js.Promise[Response] = ArchiveHandler.year(c)

  /** 板の head.txt */
  @route("[bbs]/head.txt")
  @JSExportTopLevel("boardHeadHandler", "server")
  def boardHeadHandler(c: HonoContextFacade): js.Promise[Response] = BoardFileHandler.head(c)

  /** 板の SETTING.TXT */
  @route("[bbs]/SETTING.TXT")
  @JSExportTopLevel("boardSettingsHandler", "server")
  def boardSettingsHandler(c: HonoContextFacade): js.Promise[Response] = BoardFileHandler.settings(c)

  /** 認証・登録画面を描画する */
  @route("auth/index")
  @JSExportTopLevel("authPageHandler", "server")
  def authPageHandler(c: js.Any): js.Promise[Response] = handler.auth.AuthHandler.page(c.asInstanceOf[HonoContextFacade])

  /** 本人のアカウント設定画面を描画する */
  @route("auth/account/index")
  @JSExportTopLevel("authAccountHandler", "server")
  def authAccountHandler(c: js.Any): js.Promise[Response] =
    handler.auth.AuthHandler.page(c.asInstanceOf[HonoContextFacade], accountPage = true)

  /** メールアドレスの確認リンクの画面を描画する */
  @route("auth/email/verify/index")
  @JSExportTopLevel("authEmailVerifyHandler", "server")
  def authEmailVerifyHandler(c: js.Any): js.Promise[Response] =
    handler.auth.AuthHandler.tokenPage(c.asInstanceOf[HonoContextFacade], reset = false)

  /** パスワードの再設定リンクの画面を描画する */
  @route("auth/reset/index")
  @JSExportTopLevel("authResetHandler", "server")
  def authResetHandler(c: js.Any): js.Promise[Response] =
    handler.auth.AuthHandler.tokenPage(c.asInstanceOf[HonoContextFacade], reset = true)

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

  // SjisEncoding（R-01案A）の実装そのものを exhaustive に検証するための診断用export。
  // HTTPルーティングからは呼ばれない（@route を付けていない）。
  @JSExportTopLevel("sjisEncode", "server")
  def sjisEncode(text: String): Uint8Array = SjisEncoding.encode(text)

  @JSExportTopLevel("sjisDecode", "server")
  def sjisDecode(bytes: Uint8Array): String = SjisEncoding.decode(bytes)
}
