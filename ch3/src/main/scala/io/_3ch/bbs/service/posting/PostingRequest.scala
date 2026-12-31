package io._3ch.bbs.service.posting

import io._3ch.bbs.model.posting.PostingError
import io._3ch.bbs.external.web.Request

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array

/**
  * bbs.cgi へのリクエストのうち、投稿処理が読むヘッダと cf の値
  *
  * 無いヘッダは、型が String なら空文字列
  * 本文は body を呼んだときに読む
  *
  * @param method HTTPメソッド
  * @param contentType Content-Type
  * @param referer Referer
  * @param userAgent User-Agent
  * @param secChUa Sec-CH-UA
  * @param secChUaFullVersionList Sec-CH-UA-Full-Version-List
  * @param accept Accept
  * @param acceptLanguage Accept-Language
  * @param acceptEncoding Accept-Encoding
  * @param deviceInformation X-Ch3-Device-Information
  * @param clientIp Client-IP
  * @param connectingIp CF-Connecting-IP
  * @param forwardedFor X-Forwarded-For
  * @param forwarded Forwarded
  * @param via Via
  * @param asn 自律システム番号
  * @param country 国
  * @param region 地域
  * @param city 市
  * @param body 本文の読み取り
  * @param clientPort 接続元ポート
  * @param serverIp 宛先IP
  * @param serverPort 宛先ポート
  * @param cookie Cookie
  */
final case class PostingRequest(
    method: String,
    contentType: String,
    referer: String,
    userAgent: String,
    secChUa: String,
    secChUaFullVersionList: Option[String],
    accept: String,
    acceptLanguage: String,
    acceptEncoding: String,
    deviceInformation: String,
    clientIp: String,
    connectingIp: Option[String],
    forwardedFor: String,
    forwarded: String,
    via: String,
    asn: Option[String],
    country: Option[String],
    region: Option[String],
    city: Option[String],
    body: () => Future[Uint8Array] = () => Future.successful(new Uint8Array(0)),
    clientPort: Option[Int] = None,
    serverIp: Option[String] = None,
    serverPort: Option[Int] = None,
    cookie: String = ""
) {

  /**
    * UA に Client Hints を連結して返します
    *
    * 完全版（full-version-list）があればそちらを使う
    *
    * @return 連結した文字列
    */
  def browserUserAgent: String = userAgent + secChUaFullVersionList.getOrElse(secChUa)

  /**
    * Accept・Accept-Language・Accept-Encoding を連結して返します
    *
    * @return 連結した文字列
    */
  def browserInfo: String = "Accept:" + accept + "Accept-Language:" + acceptLanguage + "Accept-Encoding:" + acceptEncoding

  /**
    * Client Hints を連結した UA が Monazilla/1.00 で始まるかを判定します
    *
    * @return 専用ブラウザかどうか
    */
  def isMonazilla: Boolean = PostingRequest.Monazilla.test(browserUserAgent)

  /**
    * Cookieに名前と値の組があるかを判定します
    *
    * @param pair Cookieの名前と値の組（名前=値）
    * @return 判定結果
    */
  def hasCookie(pair: String): Boolean = cookie.split(";").exists(_.trim == pair)

  /**
    * 表示用のホストを返します
    *
    * 接続元 IP（無ければ null）に、それと異なる最初の転送ヘッダを <…> で付ける
    *
    * @return 表示用のホスト
    */
  def host: String = {
    val ip = connectingIp.getOrElse("null")
    Seq(forwardedFor, forwarded, via).find(v => v.nonEmpty && !connectingIp.contains(v)).fold(ip)(v => s"$ip<$v>")
  }

  /**
    * リクエストのメソッドとヘッダを検査します
    *
    * 複数あてはまるときは従来の判定順で最初のものを返す
    *
    * @return 拒否理由
    */
  def validate: Option[PostingError] = {
    if (method != "POST") Some(PostingError.MethodNotPost)
    else if (!contentType.contains("application/x-www-form-urlencoded")) Some(PostingError.BrokenBody(contentType))
    else if (!PostingRequest.Referer.test(referer) && !PostingRequest.LocalReferer.test(referer)) Some(PostingError.InvalidReferer(referer))
    else if (userAgent.length < 7 || userAgent.length > 384 || PostingRequest.NonAscii.test(userAgent))
      Some(PostingError.InvalidUserAgent(userAgent))
    else if (clientIp.nonEmpty) Some(PostingError.ProxyHeader(clientIp))
    else None
  }
}

/**
  * PostingRequestの読み取り
  */
object PostingRequest {

  /** 専用ブラウザの UA の先頭に一致する正規表現 */
  private val Monazilla = new js.RegExp("^Monazilla/1.00")

  /** 受け付ける referer の正規表現 */
  private val Referer = new js.RegExp("^https?://www\\.(3ch\\.io|3chbbs\\.com)(:[0-9]+)?([/?#]|$)")

  /** ローカル開発で受け付ける referer の正規表現 */
  private val LocalReferer = new js.RegExp("^http://127\\.0\\.0\\.1:878[78]([/?#]|$)")

  /** ASCII の印字文字以外に一致する正規表現 */
  private val NonAscii = new js.RegExp("[^ -~]")

  /**
    * Request から投稿処理が読む値を取り出します
    *
    * cf が無いか値が null・undefined の項目は None
    * 接続ポートと宛先 IP は cf.edge の値だけを使い、不正な値は None
    *
    * @param request リクエスト
    * @return 投稿リクエスト
    */
  def from(request: Request): PostingRequest = {
    def header(name: String): String = Option(request.headers.get(name)).getOrElse("")
    val cf = request.cf.toOption
    def metadata(name: String): Option[String] = cf.flatMap { c =>
      val value = c.selectDynamic(name)
      if (value == null || js.isUndefined(value)) None else Some(js.Dynamic.global.String(value).asInstanceOf[String])
    }
    // 利用者が任意に送れる同名のヘッダーは参照しない
    def edgeValue(name: String): Option[String] = cf.flatMap { c =>
      val edge = c.selectDynamic("edge")
      if (edge == null || js.isUndefined(edge)) None
      else {
        val v = edge.selectDynamic(name)
        Option.when(js.typeOf(v) == "string" || js.typeOf(v) == "number")(v.toString)
      }
    }
    def port(name: String): Option[Int] =
      edgeValue(name).filter(_.matches("[0-9]{1,5}")).flatMap(_.toIntOption).filter(p => p >= 1 && p <= 65535)
    def address(ip: String): Boolean =
      if (ip.contains(":")) ip.matches("[0-9a-fA-F:]{2,39}") &&
      scala.util.Try(new io._3ch.bbs.external.web.URL(s"http://[$ip]/")).isSuccess
      else {
        val octets = ip.split("[.]", -1)
        octets.length == 4 && octets.forall(s => s.matches("0|[1-9][0-9]{0,2}") && s.toInt <= 255)
      }
    PostingRequest(
      cookie = header("cookie"),
      clientPort = port("client_port"),
      serverPort = port("server_port"),
      serverIp = edgeValue("server_ip").filter(address),
      method = request.method,
      contentType = header("content-type"),
      referer = header("referer"),
      userAgent = header("user-agent"),
      secChUa = header("sec-ch-ua"),
      secChUaFullVersionList = Option(request.headers.get("sec-ch-ua-full-version-list")),
      accept = header("accept"),
      acceptLanguage = header("accept-language"),
      acceptEncoding = header("accept-encoding"),
      deviceInformation = header("x-ch3-device-information"),
      clientIp = header("client-ip"),
      connectingIp = Option(request.headers.get("CF-Connecting-IP")),
      forwardedFor = header("x-forwarded-for"),
      forwarded = header("forwarded"),
      via = header("via"),
      asn = metadata("asn"),
      country = metadata("country"),
      region = metadata("region"),
      city = metadata("city"),
      body = () => request.arrayBuffer().toFuture.map(new Uint8Array(_))
    )
  }
}
