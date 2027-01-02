package io._3ch.ch3.handler

import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.middleware.ErrorResponses

import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * どのルートにも一致しない要求のハンドラ
  */
object NotFoundHandler {

  /**
    * 404の画面
    *
    * ファイルルートで表せないので、app/server.ts で Hono の notFound に登録する
    *
    * @param c リクエストコンテキスト
    * @return 404の画面
    */
  @JSExportTopLevel("notFoundHandler", "server")
  def index(c: HonoContextFacade): Response = ErrorResponses.notFound(new URL(c.request.url).pathname)
}
