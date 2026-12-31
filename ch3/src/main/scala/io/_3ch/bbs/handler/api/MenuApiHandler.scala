package io._3ch.bbs.handler.api

import hx4s.annotation.route
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.Responses
import io._3ch.bbs.model.entity.Thread
import io._3ch.bbs.service.MenuService
import io._3ch.common.model.SubjectText

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 板一覧の画面のAPIハンドラ
  *
  * 右サイドバーをブラウザが描画するために使う
  */
object MenuApiHandler {

  /**
    * 右サイドバーのスレッド
    *
    * 勢いの強いスレッドと、更新の新しいスレッドを返します
    * BBSMENUに載せていない板のスレッドは含めない
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> スレッド | 失敗 -> エラー)
    */
  @route("api/threads/index")
  @JSExportTopLevel("menuThreadsHandler", "server")
  def threads(c: HonoContextFacade): js.Promise[Response] = MenuService.sidebar(ServiceDependencies.menu(c.env)).map { sidebar =>
    json(js.Dynamic.literal(
      trending = sidebar.trending.map(describe).toJSArray,
      recent = sidebar.recent.map(describe).toJSArray
    ))
  }.toJSPromise

  private def describe(thread: Thread): js.Object = js.Dynamic.literal(
    url = s"/test/read.cgi/${thread.boardId.value}/${thread.threadKey.value}/",
    title = SubjectText.decode(thread.displayTitle.value),
    count = thread.resnum,
    postedAt = thread.lastPostedAt.toDouble
  )

  private def json(body: js.Object): Response = Responses.response(
    js.JSON.stringify(body),
    200,
    js.Dictionary("Content-Type" -> "application/json; charset=UTF-8", "Cache-Control" -> "public, max-age=60")
  )
}
