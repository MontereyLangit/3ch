package io._3ch.ch3.handler

import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Request, Response, URL}
import io._3ch.ch3.middleware.ErrorResponses

import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 3chiko.html のハンドラ
  *
  * SSRに移行していない画面を Workers Static Assets から返す
  */
object LegacyFrontendHandler {

  /** 板IDのパスパラメータの形式 */
  private val BoardPattern = "[a-zA-Z0-9\\-_]+"

  /**
    * トップページ
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 3chiko.html | 失敗 -> エラー)
    */
  @route("index")
  @JSExportTopLevel("homeHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = serve(c)

  /**
    * 過去ログ倉庫
    *
    * 目次とスレ帯ごとの一覧を表示します
    * 板IDの形式が不正 -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 3chiko.html | 失敗 -> エラー)
    */
  @route("[bbs]/kako/index")
  @route("[bbs]/kako/[year]/index")
  @JSExportTopLevel("archivePageHandler", "server")
  def archive(c: HonoContextFacade): js.Promise[Response] =
    if (c.req.param("bbs").exists(_.matches(BoardPattern))) serve(c)
    else js.Promise.resolve[Response](ErrorResponses.notFound(new URL(c.request.url).pathname))

  private def serve(c: HonoContextFacade): js.Promise[Response] = {
    val asset = js.Dynamic.newInstance(js.Dynamic.global.Request)(new URL("/3chiko.html", c.request.url), c.request)
    c.env.ASSETS.fetch(asset.asInstanceOf[Request])
  }
}
