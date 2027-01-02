package io._3ch.ch3.middleware

import io._3ch.ch3.external.web.{Response, ResponseInit}

/**
  * ブラウザに端末情報（Client Hints）の送信を求めるMiddleware
  */
object ClientHintsMiddleware {

  /**
    * 応答を複製し、Accept-CHヘッダーを付けます
    *
    * 転送やfetchの応答はヘッダーを変更できないので、本文と状態を保ったまま複製する
    *
    * @param response 応答
    * @return Accept-CHヘッダーを付けた応答
    */
  def accept(response: Response): Response = {
    val init = new ResponseInit {}
    init.status = response.status
    init.statusText = response.statusText
    init.headers = response.headers
    val copy = new Response(response.body, init)
    copy.headers.set(
      "Accept-CH",
      "Sec-CH-UA-Platform, Sec-CH-UA-Platform-Version, Sec-CH-UA-Model, Sec-CH-UA-Arch, Sec-CH-UA-Mobile, Sec-CH-UA-Full-Version-List"
    )
    copy
  }
}
