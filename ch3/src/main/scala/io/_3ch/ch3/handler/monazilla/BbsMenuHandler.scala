package io._3ch.ch3.handler.monazilla

import io._3ch.ch3.di.ServiceDependencies
import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.interceptor.ErrorResponseInterceptor
import io._3ch.ch3.external.web.Response
import io._3ch.ch3.MonazillaRenderer
import io._3ch.ch3.views.BbsMenuView
import io._3ch.ch3.service.MenuService
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板一覧（BBSMENU）ハンドラ
  */
private[ch3] object BbsMenuHandler {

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
  def bbsMenu(c: HonoContextFacade): js.Promise[Response] = ErrorResponseInterceptor.guard("/bbsmenu.html") {
    MenuService.boards(ServiceDependencies.menu(c.env)).map { rows =>
      // カテゴリの変更・板の非掲載化は投稿時刻から判定できないため、古い一覧で304を返さない
      val generated = new js.Date().asInstanceOf[js.Dynamic].toLocaleString("ja-JP").asInstanceOf[String]
      MonazillaRenderer.respond(
        BbsMenuView(rows, generated),
        extra = Seq("cache-control" -> "no-store")
      )
    }
  }.toJSPromise
}
