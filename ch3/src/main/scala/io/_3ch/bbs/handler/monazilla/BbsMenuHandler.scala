package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.PublicRequest
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.MonazillaRenderer
import io._3ch.bbs.views.BbsMenuView
import io._3ch.bbs.service.MenuService
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * 板一覧（BBSMENU）ハンドラ
  */
private[bbs] object BbsMenuHandler {

  /**
    * 板一覧（BBSMENU）
    *
    * Webと専ブラで共有する板一覧（/bbsmenu.html）を描画します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 板一覧 | 失敗 -> エラー)
    */
  @route("bbsmenu.html")
  @JSExportTopLevel("bbsMenuHandler", "server")
  def bbsMenu(c: HonoContextFacade): js.Promise[Response] = serveBbsMenu(PublicRequest.from(c)).toJSPromise

  private def serveBbsMenu(req: PublicRequest): Future[Response] = guard("/bbsmenu.html") {
    MenuService.boards(ServiceDependencies.menu(req.env)).map { rows =>
      // カテゴリの変更・板の非掲載化は投稿時刻から判定できないため、古い一覧で304を返さない
      val generated = new js.Date().asInstanceOf[js.Dynamic].toLocaleString("ja-JP").asInstanceOf[String]
      MonazillaRenderer.respond(
        BbsMenuView(rows, generated),
        extra = Seq("cache-control" -> "no-store")
      )
    }
  }
}
