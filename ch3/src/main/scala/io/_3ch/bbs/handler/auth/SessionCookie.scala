package io._3ch.bbs.handler.auth

import io._3ch.bbs.external.web.{Request, URL}
import io._3ch.bbs.handler.PlainHttp
import io._3ch.bbs.model.auth.AuthClient
import io._3ch.bbs.model.posting.KeyIp

import scala.util.Try

/**
  * WrtAgreementKey Cookieの読み書き
  */
object SessionCookie {

  /** Cookie名 */
  val Name = "WrtAgreementKey"

  /** 平文の通信でもCookieを出してよい開発用のホスト */
  private val LocalHosts = Set("localhost", "127.0.0.1")

  /**
    * 要求からCookieの値を読みます
    *
    * 同じ名前のCookieが複数あれば先頭を使う
    *
    * @param request リクエスト
    * @return Cookieの値
    */
  def read(request: Request): Option[String] = value(request, Name)

  /**
    * セッションのSet-Cookieを作ります
    *
    * HTTPSか開発用のホストでなければ、平文で流れないようにNone
    *
    * @param requestUrl 要求のURL
    * @param value 資格情報の値
    * @param expiresAt 期限（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return Set-Cookieの値
    */
  def issue(requestUrl: String, value: String, expiresAt: Long, now: Long): Option[String] =
    attributes(requestUrl).map(build(value, expiresAt, now, _))

  /**
    * 投稿で使うセッションのSet-Cookieを作ります
    *
    * HTTPで接続した専ブラには、SecureとSameSiteを付けずに平文で渡す（KB-53）
    * それ以外は issue と同じ
    *
    * @param request リクエスト
    * @param value 資格情報の値
    * @param expiresAt 期限（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return Set-Cookieの値
    */
  def issueForPosting(request: Request, value: String, expiresAt: Long, now: Long): Option[String] =
    postingAttributes(request).map(build(value, expiresAt, now, _))

  /**
    * 投稿の要求にCookieを発行できるかを判定します
    *
    * @param request リクエスト
    * @return 発行できるならtrue
    */
  def canIssueForPosting(request: Request): Boolean = postingAttributes(request).nonEmpty

  private def postingAttributes(request: Request): Option[String] =
    if (PlainHttp.isMonazilla(request)) Some("; Path=/; HttpOnly") else attributes(request.url)

  private def build(value: String, expiresAt: Long, now: Long, attributes: String): String =
    s"$Name=$value; Max-Age=${math.max(0L, (expiresAt - now) / 1000)}$attributes"

  /**
    * Cookieを消すSet-Cookieを作ります
    *
    * HTTPSか開発用のホストでなければNone
    *
    * @param requestUrl 要求のURL
    * @return Set-Cookieの値
    */
  def clear(requestUrl: String): Option[String] = attributes(requestUrl).map(attributes => s"$Name=; Max-Age=0$attributes")

  /**
    * 要求元を読みます
    *
    * 接続元IPはCloudflareが付けるヘッダーだけを使い、IPv6は展開する
    *
    * @param request リクエスト
    * @return 要求元
    */
  def client(request: Request): AuthClient = {
    def header(name: String): String = Option(request.headers.get(name)).getOrElse("")
    AuthClient(KeyIp.canonical(header("CF-Connecting-IP")), header("User-Agent"))
  }

  /**
    * 指定した名前のCookieの値を読みます
    *
    * @param request リクエスト
    * @param name Cookieの名前
    * @return Cookieの値
    */
  private[auth] def value(request: Request, name: String): Option[String] =
    Option(request.headers.get("Cookie")).getOrElse("").split(";").iterator.map(_.trim)
      .collectFirst { case pair if pair.startsWith(s"$name=") => pair.drop(name.length + 1) }.filter(_.nonEmpty)

  /**
    * CookieのSecureなどの属性を返します
    *
    * 開発用のホストのHTTPではSecureを付けない
    * それ以外のHTTPと不正なURLはNone
    *
    * @param requestUrl 要求のURL
    * @return Set-Cookieの属性の文字列
    */
  private[auth] def attributes(requestUrl: String): Option[String] = Try(new URL(requestUrl)).toOption.flatMap { url =>
    if (url.protocol == "https:") Some("; Path=/; Secure; HttpOnly; SameSite=Lax")
    else Option.when(LocalHosts.contains(url.hostname))("; Path=/; HttpOnly; SameSite=Lax")
  }
}
