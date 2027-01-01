package io._3ch.bbs.handler

import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Response, URL}
import io._3ch.bbs.middleware.ErrorResponses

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
