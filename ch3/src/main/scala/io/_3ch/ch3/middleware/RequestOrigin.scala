package io._3ch.ch3.middleware

import io._3ch.ch3.external.web.{Request, URL}

/**
  * 要求元のサイトの確認
  */
object RequestOrigin {

  /**
    * 自サイトの画面からの要求かを判定します
    *
    * @param request リクエスト
    * @return Originヘッダーが要求先と一致する場合はtrue
    */
  def isSame(request: Request): Boolean = Option(request.headers.get("Origin")).contains(new URL(request.url).origin)
}
