package io._3ch.ch3.middleware

import io._3ch.ch3.util.{PlainHttp, Responses}
import io._3ch.ch3.external.web.{Request, Response, URL}

import scala.scalajs.js

/**
  * 暗号化されていないHTTPの要求をHTTPSへ転送するMiddleware
  *
  * HTTPSに対応しない専ブラだけHTTPのまま受け付け、それ以外はHTTPSへ転送する
  */
object PlainHttpMiddleware {

  /** 転送しない開発用のホスト（localhostとその下の名前、IPv4アドレス） */
  private val DevelopmentHost = "(?:[a-z0-9-]+\\.)*localhost|[0-9]+(?:\\.[0-9]+){3}"

  /**
    * HTTPSへの転送の応答を作ります
    *
    * UAによって応答が変わるので、途中のキャッシュには保存させない
    *
    * @param request リクエスト
    * @return 転送の応答（HTTPS、専ブラ、開発用のホストならNone）
    */
  def redirect(request: Request): Option[Response] =
    Option.when(PlainHttp.isPlain(request) && !PlainHttp.isMonazilla(request) && !new URL(request.url).hostname.matches(DevelopmentHost))(
      Responses.response(
        null,
        308,
        js.Dictionary("Location" -> s"https:${request.url.stripPrefix("http:")}", "Cache-Control" -> "no-store")
      )
    )
}
