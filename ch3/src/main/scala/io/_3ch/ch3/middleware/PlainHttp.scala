package io._3ch.ch3.middleware

import io._3ch.ch3.util.Responses
import io._3ch.ch3.external.web.{Request, Response, URL}
import io._3ch.ch3.service.posting.PostingRequest

import scala.scalajs.js

/**
  * 暗号化されていないHTTPの要求の扱い
  *
  * HTTPSに対応しない専ブラだけHTTPのまま受け付け、それ以外はHTTPSへ転送する
  */
object PlainHttp {

  /** 転送しない開発用のホスト（localhostとその下の名前、IPv4アドレス） */
  private val DevelopmentHost = "(?:[a-z0-9-]+\\.)*localhost|[0-9]+(?:\\.[0-9]+){3}"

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

  /**
    * HTTPSへの転送の応答を作ります
    *
    * UAによって応答が変わるので、途中のキャッシュには保存させない
    *
    * @param request リクエスト
    * @return 転送の応答（HTTPS、専ブラ、開発用のホストならNone）
    */
  def redirect(request: Request): Option[Response] =
    Option.when(isPlain(request) && !isMonazilla(request) && !new URL(request.url).hostname.matches(DevelopmentHost))(
      Responses.response(
        null,
        308,
        js.Dictionary("Location" -> s"https:${request.url.stripPrefix("http:")}", "Cache-Control" -> "no-store")
      )
    )
}
