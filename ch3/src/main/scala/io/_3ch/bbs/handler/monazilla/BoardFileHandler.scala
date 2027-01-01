package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.di.ServiceDependencies
import io._3ch.bbs.util.Responses
import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Response, URL}
import io._3ch.bbs.middleware.ErrorResponses
import io._3ch.bbs.model.entity.Board
import io._3ch.bbs.service.BoardService
import io._3ch.common.model.BoardId
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * 板の設定ファイルハンドラ
  */
private[bbs] object BoardFileHandler {

  /**
    * head.txt
    *
    * head.txt(板概要・ローカルルール)をSJISで返します。
    * 登録されていない板は空の本文を返す
    * 板IDが不正 -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> head.txt | 失敗 -> エラー)
    */
  @route("[bbs]/head.txt")
  @JSExportTopLevel("boardHeadHandler", "server")
  def head(c: HonoContextFacade): js.Promise[Response] = serve(c)(_.headTxt)

  /**
    * SETTING.TXT
    *
    * SETTING.TXT(板設定)をSJISで返します。
    * 登録されていない板は既定の設定を返す
    * 板IDが不正 -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> SETTING.TXT | 失敗 -> エラー)
    */
  @route("[bbs]/SETTING.TXT")
  @JSExportTopLevel("boardSettingsHandler", "server")
  def settings(c: HonoContextFacade): js.Promise[Response] = serve(c)(_.settingTxt.toString)

  private def serve(c: HonoContextFacade)(text: Board => String): js.Promise[Response] = {
    val path = new URL(c.request.url).pathname
    c.req.param("bbs").toOption.flatMap(BoardId.create(_).toOption).fold(Future.successful(ErrorResponses.notFound(path))) { bbs =>
      ErrorResponses.guard(path) {
        BoardService.board(ServiceDependencies.board(c.env)).run(bbs)
          .map(board => Responses.revised(text(board), board.updatedAt, c.req.header("If-Modified-Since").getOrElse("")))
      }
    }.toJSPromise
  }
}
