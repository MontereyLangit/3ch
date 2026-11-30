package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.{PostingText, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** `/{bbs}/head.txt` と `/{bbs}/SETTING.TXT` の配信 */
private[handler] object BoardFileHandler {
  def head(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/head.txt") {
    read(req.env, s"$bbs/head.txt").map(stored => Responses.plain(stored.getOrElse(""), "plain", "Shift_JIS"))
  }

  def settings(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/SETTING.TXT") {
    read(req.env, s"$bbs/SETTING.TXT").map { stored =>
      Responses.plain(stored.getOrElse(PostingText.settingTxtDefault).replace("<DIR_NAME>", bbs), "plain", "Shift_JIS")
    }
  }
}
