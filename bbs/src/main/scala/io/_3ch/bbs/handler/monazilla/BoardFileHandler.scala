package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.{PostingText, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** `/{bbs}/head.txt` と `/{bbs}/SETTING.TXT` の配信 */
private[bbs] object BoardFileHandler {
  @route("[bbs]/head.txt")
  @JSExportTopLevel("boardHeadHandler", "server")
  def head(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveHead)

  @route("[bbs]/SETTING.TXT")
  @JSExportTopLevel("boardSettingsHandler", "server")
  def settings(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveSettings)

  private def serveHead(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/head.txt") {
    read(req.env, s"$bbs/head.txt").map(stored => Responses.plain(stored.getOrElse(""), "plain", "Shift_JIS"))
  }

  private def serveSettings(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/SETTING.TXT") {
    read(req.env, s"$bbs/SETTING.TXT").map { stored =>
      Responses.plain(stored.getOrElse(PostingText.settingTxtDefault).replace("<DIR_NAME>", bbs), "plain", "Shift_JIS")
    }
  }
}
