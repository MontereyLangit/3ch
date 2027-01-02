package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.web.{HttpClient, URL}
import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.model.auth.{ExternalIdentity, OAuthAttempt}
import io._3ch.ch3.repository.ExternalIdentityProvider
import io._3ch.ch3.util.AuthCrypto

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * MisskeyのOAuth 2.0（認可コードとPKCE）
  *
  * 事前登録の代わりに、クライアント情報のページのURLをclient_idにする
  * MiAuthは他人に承認させた結果を横取りできるので使わないこと
  * 許可したホストだけを使い、受け取ったアクセストークンは保存しない
  */
object MisskeyIdentityProvider {

  /**
    * 登録が無いホストの信頼度
    *
    * 信頼済みにするには、oauth_providersのtrust_levelを変える
    */
  private val DefaultTrust = 3

  /** ホスト名の形式 */
  private val HostPattern = "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]"

  /** クライアント情報のページのパス */
  private val ClientPath = "/auth/oauth/client/"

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

  private def clientId(callbackUrl: String): String = new URL(callbackUrl).origin + ClientPath

  private def authorizeUrl(host: String)(attempt: OAuthAttempt, callbackUrl: String): Future[String] =
    AuthCrypto.codeChallenge(attempt.verifier).map { challenge =>
      s"https://$host/oauth/authorize?" + HttpClient.encodeQuery(Seq(
        "client_id" -> clientId(callbackUrl),
        "redirect_uri" -> callbackUrl,
        "response_type" -> "code",
        "scope" -> "read:account",
        "state" -> attempt.state,
        "code_challenge" -> challenge,
        "code_challenge_method" -> "S256"
      ))
    }

  private def identify(host: String)(
      params: Map[String, String],
      attempt: OAuthAttempt,
      callbackUrl: String
  ): Future[Option[ExternalIdentity]] = {
    val code = params.get("code").filter(value => value.nonEmpty && params.get("state").contains(attempt.state))
    code.fold(Future.successful(Option.empty[ExternalIdentity])) { code =>
      for {
        body <- HttpClient.submitForm(
          s"https://$host/oauth/token",
          Seq(
            "grant_type" -> "authorization_code",
            "code" -> code,
            "client_id" -> clientId(callbackUrl),
            "redirect_uri" -> callbackUrl,
            "code_verifier" -> attempt.verifier
          )
        )
        token = body.flatMap(JsonObject.parse).flatMap(_.text("access_token"))
        account <- token.fold(Future.successful(Option.empty[String])) { token =>
          HttpClient.submitJson(s"https://$host/api/i", js.Dictionary("i" -> token))
        }
      } yield
        for {
          user <- account.flatMap(JsonObject.parse)
          id <- user.text("id").filter(_.matches("[0-9A-Za-z_-]{1,255}"))
        } yield ExternalIdentity(s"https://$host", id, user.text("username").filter(_.matches("[0-9A-Za-z_]{1,64}")))
    }
  }
}
