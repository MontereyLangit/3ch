package io._3ch.bbs.handler

import io._3ch.bbs.external.web.{Request, Response}
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** 3chiko.html の配信（トップページ、read.cgi、過去ログ倉庫） */
private[handler] object LegacyFrontend {

  /**
    * 3chiko.html
    *
    * Workers Static Assets（env.ASSETS）から取得して返します
    *
    * @param req リクエスト
    * @return 3chiko.htmlのレスポンス
    */
  def serve(req: PublicRequest): Future[Response] = {
    val assetUrl = js.Dynamic.newInstance(js.Dynamic.global.URL)("/3chiko.html", req.url)
    val assetRequest = js.Dynamic.newInstance(js.Dynamic.global.Request)(assetUrl, req.request)
    req.env.ASSETS.fetch(assetRequest.asInstanceOf[Request]).toFuture
  }
}
