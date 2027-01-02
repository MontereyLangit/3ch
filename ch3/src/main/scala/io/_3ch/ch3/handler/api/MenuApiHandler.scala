package io._3ch.ch3.handler.api

import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.util.Responses
import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.web.Response
import io._3ch.ch3.model.entity.Thread
import io._3ch.ch3.service.MenuService
import io._3ch.ch3.common.model.{MenuThread, MenuThreads, SubjectText}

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
    json(MenuThreads(
      trending = sidebar.trending.iterator.map(describe).toList,
      recent = sidebar.recent.iterator.map(describe).toList
    ))
  }.toJSPromise

  private def describe(thread: Thread): MenuThread = MenuThread(
    url = s"/test/read.cgi/${thread.boardId.value}/${thread.threadKey.value}/",
    title = SubjectText.decode(thread.displayTitle.value),
    count = thread.resnum,
    postedAt = thread.lastPostedAt.toDouble
  )

  private def encode(thread: MenuThread): js.Object = js.Dynamic.literal(
    url = thread.url,
    title = thread.title,
    count = thread.count,
    postedAt = thread.postedAt
  )

  private def json(body: MenuThreads): Response = Responses.response(
    js.JSON.stringify(js.Dynamic.literal(
      trending = body.trending.map(encode).toJSArray,
      recent = body.recent.map(encode).toJSArray
    )),
    200,
    js.Dictionary("Content-Type" -> "application/json; charset=UTF-8", "Cache-Control" -> "public, max-age=60")
  )
}
