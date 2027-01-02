package io._3ch.ch3.util

import io._3ch.ch3.external.web.{Request, URL}
import io._3ch.ch3.service.posting.PostingRequest

/**
  * 暗号化されていないHTTPの要求の判定
  */
object PlainHttp {

  /**
    * HTTPの要求かどうかを判定します
    *
    * @param request リクエスト
    * @return HTTPならtrue
    */
  def isPlain(request: Request): Boolean = new URL(request.url).protocol == "http:"

  /**
    * HTTPで接続した専ブラかどうかを判定します
    *
    * @param request リクエスト
    * @return HTTPで、UAがMonazilla/1.00で始まればtrue
    */
  def isMonazilla(request: Request): Boolean =
    isPlain(request) && PostingRequest.isMonazilla(Option(request.headers.get("User-Agent")).getOrElse(""))
}
