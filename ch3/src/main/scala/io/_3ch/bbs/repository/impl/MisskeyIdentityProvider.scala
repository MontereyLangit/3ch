package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.web.{HttpClient, JsonObject}
import io._3ch.bbs.model.auth.{ExternalIdentity, OAuthAttempt}
import io._3ch.bbs.repository.ExternalIdentityProvider

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * MisskeyのMiAuth
  *
  * アプリの事前登録が要らず、要求ごとのセッションIDで結果を受け取る
  * 許可したホストだけを使い、受け取ったアクセストークンは保存しない
  */
object MisskeyIdentityProvider {

  /** 登録が無いホストの信頼度。信頼済みにするには、oauth_providersのtrust_levelを変える */
  private val DefaultTrust = 3

  /** ホスト名の形式 */
  private val HostPattern = "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]"

  /**
    * 設定したホストのプロバイダを組み立てます
    *
    * 形式の不正なホスト名は無視する
    *
    * @param hosts ホスト名（コンマ区切り）
    * @return プロバイダ
    */
  def providers(hosts: String): Vector[ExternalIdentityProvider] =
    hosts.split(",").toVector.map(_.trim.toLowerCase).filter(_.matches(HostPattern)).distinct.map { host =>
      ExternalIdentityProvider(
        key = host,
        name = host,
        issuer = s"https://$host",
        defaultTrust = DefaultTrust,
        authorizeUrl = authorizeUrl(host),
        identify = identify(host)
      )
    }

  private def authorizeUrl(host: String)(attempt: OAuthAttempt, callbackUrl: String): Future[String] = Future.successful(
    s"https://$host/miauth/${attempt.state}?" +
      HttpClient.encodeQuery(Seq("name" -> "３ちゃんねる", "callback" -> callbackUrl, "permission" -> "read:account"))
  )

  private def identify(host: String)(
      params: Map[String, String],
      attempt: OAuthAttempt,
      callbackUrl: String
  ): Future[Option[ExternalIdentity]] =
    if (!params.get("session").contains(attempt.state)) Future.successful(None)
    else HttpClient.submitEmptyJson(s"https://$host/api/miauth/${attempt.state}/check").map { body =>
      for {
        result <- body.flatMap(JsonObject.parse).filter(_.boolean("ok").contains(true))
        user <- result.child("user")
        id <- user.text("id").filter(_.matches("[0-9A-Za-z_-]{1,255}"))
      } yield ExternalIdentity(s"https://$host", id, user.text("username").filter(_.matches("[0-9A-Za-z_]{1,64}")))
    }
}
