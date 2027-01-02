package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.web.HttpClient
import io._3ch.ch3.common.model.JsonObject

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * Cloudflare Turnstileのサーバー検証
  */
object TurnstileRepository {

  /** 検証のURL */
  private val VerifyUrl = "https://challenges.cloudflare.com/turnstile/v0/siteverify"

  /** Turnstileのトークンの最大の文字数 */
  private val MaxTokenLength = 2048

  /**
    * トークンを検証します
    *
    * 検証サービスと通信できないときは、検証失敗とする
    * 別のホストで解いたトークンは認めない
    *
    * @param secret 秘密鍵
    * @param hostname 認証画面のホスト名
    * @param token トークン
    * @param ip 接続元IP
    * @return 検証に成功したか
    */
  def verify(secret: String, hostname: String)(token: String, ip: String): Future[Boolean] =
    if (token.isEmpty || token.length > MaxTokenLength) Future.successful(false)
    else HttpClient.submitForm(VerifyUrl, Seq("secret" -> secret, "response" -> token, "remoteip" -> ip)).map { body =>
      body.flatMap(JsonObject.parse).exists(result =>
        result.boolean("success").contains(true) && result.text("hostname").contains(hostname)
      )
    }
}
