package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.handler.{PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.model.entity.Board
import io._3ch.bbs.service.BoardService
import io._3ch.common.model.BoardId
import scala.scalajs.js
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
  def head(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveHead)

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
  def settings(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveSettings)

  private def serveHead(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/head.txt") {
    withStored(req, bbs)(board => Responses.revised(board.headTxt, board.updatedAt, req.header("if-modified-since")))
  }

  private def serveSettings(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/SETTING.TXT") {
    withStored(req, bbs)(board => Responses.revised(board.settingTxt.toString, board.updatedAt, req.header("if-modified-since")))
  }

  private def withStored(req: PublicRequest, bbs: String)(respond: Board => Response): Future[Response] = BoardId.create(bbs).fold(
    _ => Future.successful(notFound(req.path)),
    BoardService.board(ServiceDependencies.board(req.env)).run(_).map(respond)
  )
}
