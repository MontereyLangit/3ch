package io._3ch.bbs.handler.auth

import io._3ch.bbs.external.web.Request

/**
  * 専ブラの投稿確認に使う Cookie の読み書き
  *
  * 確認画面で確認署名を Cookie として渡し、同じ内容の再送で照合する
  */
object ConfirmationCookie {

  /** Cookie名 */
  val Name = "WrtConfirmKey"

  /** 確認を受け付ける期間（ミリ秒） */
  val LifetimeMillis = 300000L

  /**
    * 要求から確認署名を読みます
    *
    * @param request リクエスト
    * @return 確認署名
    */
  def read(request: Request): Option[String] = SessionCookie.value(request, Name)

  /**
    * 確認署名の Set-Cookie を作ります
    *
    * HTTPSか開発用のホストでなければNone
    *
    * @param requestUrl 要求のURL
    * @param value 確認署名
    * @return Set-Cookieの値
    */
  def issue(requestUrl: String, value: String): Option[String] =
    SessionCookie.attributes(requestUrl).map(attributes => s"$Name=$value; Max-Age=${LifetimeMillis / 1000}$attributes")
}
