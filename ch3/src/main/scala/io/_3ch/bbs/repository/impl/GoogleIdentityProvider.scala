package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.web.{GlobalCrypto, HttpClient, JsonObject, TextDecoder, TextEncoder}
import io._3ch.bbs.model.auth.{AuthTrust, ExternalIdentity, GoogleIdToken, OAuthAttempt}
import io._3ch.bbs.repository.ExternalIdentityProvider
import io._3ch.bbs.util.Base64Url

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array
import scala.util.Try
import scala.util.control.NonFatal

/**
  * GoogleのOpenID Connect（認可コードとPKCE）
  *
  * 利用者IDだけを使うので、メールアドレスと名前は要求しない
  */
object GoogleIdentityProvider {

  /** 認可のURL */
  private val AuthorizeUrl = "https://accounts.google.com/o/oauth2/v2/auth"

  /** 認可コードを交換するURL */
  private val TokenUrl = "https://oauth2.googleapis.com/token"

  /** 署名鍵のURL */
  private val KeysUrl = "https://www.googleapis.com/oauth2/v3/certs"

  /** 受け付けるIDトークンの最大の文字数 */
  private val MaxTokenLength = 8192

  /**
    * Googleのプロバイダを組み立てます
    *
    * @param clientId クライアントID
    * @param clientSecret クライアントシークレット
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    * @return プロバイダ
    */
  def provider(clientId: String, clientSecret: String, nowMillis: () => Long): ExternalIdentityProvider = ExternalIdentityProvider(
    key = "google",
    name = "Google",
    issuer = GoogleIdToken.Issuer,
    defaultTrust = AuthTrust.Trusted,
    authorizeUrl = authorizeUrl(clientId),
    identify = identify(clientId, clientSecret, nowMillis)
  )

  private def authorizeUrl(clientId: String)(attempt: OAuthAttempt, callbackUrl: String): Future[String] =
    GlobalCrypto.subtle.digest("SHA-256", new TextEncoder().encode(attempt.verifier)).toFuture.map { digest =>
      AuthorizeUrl + "?" + HttpClient.encodeQuery(Seq(
        "client_id" -> clientId,
        "redirect_uri" -> callbackUrl,
        "response_type" -> "code",
        "scope" -> "openid",
        "state" -> attempt.state,
        "nonce" -> attempt.nonce,
        "code_challenge" -> Base64Url.encode(new Uint8Array(digest)),
        "code_challenge_method" -> "S256",
        "prompt" -> "select_account"
      ))
    }

  private def identify(clientId: String, clientSecret: String, nowMillis: () => Long)(
      params: Map[String, String],
      attempt: OAuthAttempt,
      callbackUrl: String
  ): Future[Option[ExternalIdentity]] = {
    val code = params.get("code").filter(value => value.nonEmpty && params.get("state").contains(attempt.state))
    code.fold(Future.successful(Option.empty[ExternalIdentity])) { code =>
      for {
        body <- HttpClient.submitForm(
          TokenUrl,
          Seq(
            "code" -> code,
            "client_id" -> clientId,
            "client_secret" -> clientSecret,
            "redirect_uri" -> callbackUrl,
            "grant_type" -> "authorization_code",
            "code_verifier" -> attempt.verifier
          )
        )
        token = body.flatMap(JsonObject.parse).flatMap(_.text("id_token"))
        payload <- token.fold(Future.successful(Option.empty[JsonObject]))(verifySignature)
      } yield payload.flatMap(claims).flatMap(_.verify(clientId, attempt.nonce, nowMillis()))
    }
  }

  private def claims(payload: JsonObject): Option[GoogleIdToken] = for {
    iss <- payload.text("iss")
    aud <- payload.text("aud")
    sub <- payload.text("sub")
    exp <- payload.number("exp")
    iat <- payload.number("iat")
    nonce <- payload.text("nonce")
  } yield GoogleIdToken(iss, aud, sub, exp, iat, nonce)

  /**
    * RS256の署名を、Googleが公開している鍵で検証します
    *
    * @return 検証できたトークンの内容
    */
  private def verifySignature(token: String): Future[Option[JsonObject]] = token.split("\\.", -1) match {
    case Array(header, payload, signature) if token.length <= MaxTokenLength =>
      val decoded = for {
        head <- json(header).filter(_.text("alg").contains("RS256"))
        kid <- head.text("kid")
        body <- json(payload)
        bytes <- Base64Url.decode(signature)
      } yield (kid, body, bytes)
      decoded.fold(Future.successful(Option.empty[JsonObject])) { case (kid, body, bytes) =>
        HttpClient.fetchText(KeysUrl).flatMap { keys =>
          keys.flatMap(JsonObject.parse).flatMap(_.children("keys").find(_.text("kid").contains(kid)))
            .fold(Future.successful(false))(verify(_, bytes, s"$header.$payload"))
            .map(Option.when(_)(body))
        }
      }
    case _ => Future.successful(None)
  }

  private def verify(key: JsonObject, signature: Uint8Array, signed: String): Future[Boolean] =
    key.text("n").zip(key.text("e")).filter(_ => key.text("kty").contains("RSA")).fold(Future.successful(false)) { case (n, e) =>
      val jwk = js.Dynamic.literal(kty = "RSA", n = n, e = e, alg = "RS256", ext = true)
      val algorithm = js.Dynamic.literal(name = "RSASSA-PKCS1-v1_5", hash = "SHA-256")
      GlobalCrypto.subtle.importJwk("jwk", jwk, algorithm, false, js.Array("verify")).toFuture
        .flatMap(GlobalCrypto.subtle.verify("RSASSA-PKCS1-v1_5", _, signature, new TextEncoder().encode(signed)).toFuture)
        .recover { case NonFatal(_) => false }
    }

  private def json(part: String): Option[JsonObject] =
    Base64Url.decode(part).flatMap(bytes => Try(new TextDecoder("utf-8").decode(bytes)).toOption).flatMap(JsonObject.parse)
}
