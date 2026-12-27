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

/**
  * 板の設定ファイルハンドラ
  */
private[bbs] object BoardFileHandler {

  /**
    * 板の案内文
    *
    * 板の案内文（/板ID/head.txt）をShift_JISで返します
    * ファイルがない場合は空の本文を返す
    * 板IDが不正 -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 案内文 | 失敗 -> エラー)
    */
  @route("[bbs]/head.txt")
  @JSExportTopLevel("boardHeadHandler", "server")
  def head(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveHead)

  /**
    * 板設定
    *
    * 板設定（/板ID/SETTING.TXT）をShift_JISで返します
    * ファイルがない場合は既定の設定を返す
    * 本文中の`<DIR_NAME>`は板IDに置換
    * 板IDが不正 -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 板設定 | 失敗 -> エラー)
    */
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
