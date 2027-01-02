package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.web.TextEncoder
import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.handler.HandlerTestKit
import io._3ch.ch3.model.auth.{ExternalIdentity, OAuthAttempt, OAuthPurpose}
import io._3ch.ch3.util.Base64Url
import munit.FunSuite

import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.{ArrayBuffer, Uint8Array}

/**
  * 外部の認証サービスとのやり取りのテスト
  *
  * fetch の応答だけを差し替えて確かめる
  */
class IdentityProviderSuite extends FunSuite {
  private val Now = 1800000000000L
  private val callback = "https://www.3ch.io/auth/oauth/x/callback/"
  private val attempt = OAuthAttempt("google", "state-1", "nonce-1", "verifier-1", OAuthPurpose.SignIn, "/", None, Now)

  /** 送った要求の URL と本文 */
  private val sent = mutable.ArrayBuffer.empty[(String, String)]
  private val originalFetch = HandlerTestKit.global.fetch

  /**
    * fetch を、URL の先頭一致で応答を返す関数に差し替えます
    *
    * 一致する応答が無ければ通信の失敗にする
    *
    * @param responses URL の先頭と応答の本文の組
    */
  private def respond(responses: (String, String)*): Unit = {
    sent.clear()
    HandlerTestKit.global.fetch = (
        (url: String, init: js.Dynamic) => {
          sent += url -> init.body.asInstanceOf[js.UndefOr[String]].getOrElse("")
          responses.collectFirst { case (prefix, body) if url.startsWith(prefix) => body }
            .fold(js.Promise.reject(new js.Error("network")): js.Promise[js.Any]) { body =>
              js.Promise.resolve[js.Any](js.Dynamic.newInstance(js.Dynamic.global.Response)(body))
            }
        }
    ): js.Function2[String, js.Dynamic, js.Promise[js.Any]]
  }

  override def afterAll(): Unit = HandlerTestKit.global.fetch = originalFetch

  private val subtle = js.Dynamic.global.crypto.subtle
  private val algorithm = js.Dynamic.literal(
    name = "RSASSA-PKCS1-v1_5",
    hash = "SHA-256",
    modulusLength = 2048,
    publicExponent = new Uint8Array(js.Array[Short](1, 0, 1))
  )
  private lazy val keys: Future[js.Dynamic] =
    HandlerTestKit.fut[js.Dynamic](subtle.generateKey(algorithm, true, js.Array("sign", "verify")))

  private def encode(value: js.Object): String = Base64Url.encode(new TextEncoder().encode(js.JSON.stringify(value)))

  /**
    * 署名した ID トークンと、その公開鍵の一覧を作ります
    *
    * @param claims トークンのクレーム
    * @param header トークンのヘッダー
    * @return ID トークンと公開鍵の一覧の JSON
    */
  private def signed(claims: js.Object, header: js.Object = js.Dynamic.literal(alg = "RS256", kid = "k1")): Future[(String, String)] = for {
    pair <- keys
    body = s"${encode(header)}.${encode(claims)}"
    signature <- HandlerTestKit.fut[ArrayBuffer](subtle.sign("RSASSA-PKCS1-v1_5", pair.privateKey, new TextEncoder().encode(body)))
    jwk <- HandlerTestKit.fut[js.Dynamic](subtle.exportKey("jwk", pair.publicKey))
  } yield {
    val key = js.Dynamic.literal(kid = "k1", kty = "RSA", n = jwk.n, e = jwk.e)
    (s"$body.${Base64Url.encode(new Uint8Array(signature))}", js.JSON.stringify(js.Dynamic.literal(keys = js.Array(key))))
  }

  private def claims(nonce: String = "nonce-1"): js.Object = js.Dynamic.literal(
    iss = "https://accounts.google.com",
    aud = "client",
    sub = "1234",
    exp = Now / 1000 + 100d,
    iat = Now / 1000 - 10d,
    nonce = nonce
  )

  private val google = GoogleIdentityProvider.provider("client", "secret", () => Now)
  private val params = Map("code" -> "code-1", "state" -> "state-1")

  test("Googleへの移動ではPKCEとnonceを付け、メールアドレスを要求しない") {
    google.authorizeUrl(attempt, callback).map { url =>
      val query = js.Dynamic.newInstance(js.Dynamic.global.URL)(url).searchParams
      def value(name: String): String = query.get(name).asInstanceOf[String]
      assert(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
      assertEquals(
        Seq("scope", "state", "nonce", "redirect_uri", "code_challenge_method").map(value),
        Seq("openid", "state-1", "nonce-1", callback, "S256")
      )
      assertEquals(value("code_challenge").length, 43)
      assert(!url.contains("verifier-1"))
    }
  }

  test("GoogleのIDトークンは、署名とクレームが正しいときだけ受け付ける") {
    def identify(token: String, keys: String, params: Map[String, String] = params) = {
      respond(
        "https://oauth2.googleapis.com/token" -> js.JSON.stringify(js.Dynamic.literal(id_token = token)),
        "https://www.googleapis.com/oauth2/v3/certs" -> keys
      )
      google.identify(params, attempt, callback)
    }
    for {
      (token, keys) <- signed(claims())
      valid <- identify(token, keys)
      request = sent.head
      Array(header, _, signature) = token.split("\\."): @unchecked
      forged <- identify(
        s"$header.${encode(js.Dynamic.literal(iss = "https://accounts.google.com", aud = "client", sub = "9", exp = Now / 1000 + 100d, iat = 0, nonce = "nonce-1"))}.$signature",
        keys
      )
      unsigned <- identify(s"${encode(js.Dynamic.literal(alg = "none", kid = "k1"))}.${encode(claims())}.", keys)
      unknownKey <- identify(token, """{"keys":[]}""")
      (replayed, _) <- signed(claims("other"))
      nonce <- identify(replayed, keys)
      state <- identify(token, keys, params.updated("state", "other"))
      stateRequests = sent.length
      _ = respond()
      down <- google.identify(params, attempt, callback)
    } yield {
      assertEquals(valid, Some(ExternalIdentity("https://accounts.google.com", "1234", None)))
      assert(request._2.contains("code_verifier=verifier-1") && request._2.contains("code=code-1"))
      assertEquals(Seq(forged, unsigned, unknownKey, nonce, state, down), Seq.fill(6)(None))
      assertEquals(stateRequests, 0, "stateが違えばGoogleに問い合わせない")
    }
  }

  test("Misskeyは設定したホストだけを使い、認可コードとPKCEで利用者を特定する") {
    val providers = MisskeyIdentityProvider.providers("misskey.io, Misskey.IO,evil.example/path,localhost,127.0.0.1,")
    val misskey = providers.head
    val token = "https://misskey.io/oauth/token" -> """{"access_token":"t"}"""
    val account = "https://misskey.io/api/i" -> """{"id":"abc","username":"nick"}"""
    for {
      url <- misskey.authorizeUrl(attempt, callback)
      _ = respond(token, account)
      valid <- misskey.identify(params, attempt, callback)
      requests = sent.toVector
      _ = respond(token, account)
      state <- misskey.identify(params.updated("state", "other"), attempt, callback)
      stateRequests = sent.length
      _ = respond(account)
      refused <- misskey.identify(params, attempt, callback)
    } yield {
      assertEquals(providers.map(_.key), Vector("misskey.io"))
      assert(url.startsWith("https://misskey.io/oauth/authorize?client_id=https%3A%2F%2Fwww.3ch.io%2Fauth%2Foauth%2Fclient%2F&"))
      assert(url.contains("code_challenge_method=S256") && !url.contains("verifier-1"))
      assertEquals(valid, Some(ExternalIdentity("https://misskey.io", "abc", Some("nick"))))
      assert(requests.head._2.contains("code=code-1") && requests.head._2.contains("code_verifier=verifier-1"))
      assertEquals(requests.last._2, """{"i":"t"}""")
      assertEquals((state, stateRequests, refused), (None, 0, None))
    }
  }

  test("Turnstileは成功とホスト名の一致を確かめ、通信の失敗では通さない") {
    val verify = TurnstileRepository.verify("secret", "www.3ch.io")
    val url = "https://challenges.cloudflare.com/"
    def result(body: String): Future[Boolean] = { respond(url -> body); verify("token", "192.0.2.1") }
    for {
      valid <- result("""{"success":true,"hostname":"www.3ch.io"}""")
      body = sent.head._2
      host <- result("""{"success":true,"hostname":"evil.example"}""")
      failed <- result("""{"success":false,"hostname":"www.3ch.io"}""")
      broken <- result("<html>")
      _ = respond()
      down <- verify("token", "192.0.2.1")
      empty <- verify("", "192.0.2.1")
    } yield {
      assert(valid)
      assertEquals(body, "secret=secret&response=token&remoteip=192.0.2.1")
      assertEquals(Seq(host, failed, broken, down, empty), Seq.fill(5)(false))
    }
  }

  test("JSONの型が合わない項目は、無い項目として扱う") {
    val json = JsonObject.parse("""{"a":"x","n":1.5,"b":true,"z":null,"o":{"k":"v"},"l":[{"k":"1"},2,null]}""").get
    assertEquals((json.text("a"), json.text("n"), json.text("z"), json.text("none")), (Some("x"), None, None, None))
    assertEquals((json.number("n"), json.number("a"), json.boolean("b"), json.boolean("n")), (Some(1.5), None, Some(true), None))
    assertEquals(json.child("o").flatMap(_.text("k")), Some("v"))
    assertEquals(json.children("l").flatMap(_.text("k")), Vector("1"))
    Seq("", "[]", "null", "1", "{").foreach(text => assert(JsonObject.parse(text).isEmpty, text))
  }
}
