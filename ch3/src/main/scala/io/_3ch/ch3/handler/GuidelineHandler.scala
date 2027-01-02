package io._3ch.ch3.handler

import hx4s.annotation.route
import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.interceptor.ErrorResponseInterceptor
import io._3ch.ch3.service.MenuService
import io._3ch.ch3.views.GuidelineView

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.JSRichFutureNonThenable
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * ３ちゃんねるガイドのハンドラ
  */
object GuidelineHandler {

  /**
    * 使い方＆注意
    *
    * 各種仕様と使い方をまとめたページを描画します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> ガイド画面 | 失敗 -> エラー)
    */
  @route("guide/index")
  @JSExportTopLevel("guidelineHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = ErrorResponseInterceptor.guard(new URL(c.request.url).pathname) {
    MenuService.boards(ServiceDependencies.menu(c.env)).flatMap { menu =>
      val layout = new RenderProps {}
      layout.title = GuidelineView.Title
      c.renderPage(GuidelineView.Component(menu).rawElement, layout).toFuture
    }
  }.toJSPromise
}
