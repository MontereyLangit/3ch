package io._3ch.bbs.util

import io._3ch.bbs.external.web.{GlobalAtob, GlobalBtoa, GlobalCrypto, TextEncoder}
import io._3ch.bbs.model.federation.HttpSignature

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array
import scala.util.control.NonFatal

/**
  * HTTP署名（draft-cavage-http-signatures）のRSA鍵、署名、検証
  */
object HttpSigner {

  /** 署名のアルゴリズム */
  private val Algorithm = "RSASSA-PKCS1-v1_5"

  /**
    * 署名鍵の組
    *
    * @param publicKey 公開鍵（PEM）
    * @param privateKey 秘密鍵（PKCS#8のbase64）
    */
  final case class KeyText(publicKey: String, privateKey: String) {

    /**
      * 秘密鍵を含まない文字列にします
      *
      * @return 伏せ字にした文字列
      */
    override def toString: String = s"KeyText($publicKey, ***)"
  }

  /**
    * 署名鍵の組を作ります
    *
    * @return RSA 2048ビットの鍵の組
    */
  def generateKey(): Future[KeyText] = {
    val algorithm = js.Dynamic.literal(
      name = Algorithm,
      hash = "SHA-256",
      modulusLength = 2048,
      publicExponent = new Uint8Array(js.Array[Short](1, 0, 1))
    )
    for {
      pair <- GlobalCrypto.subtle.generateKey(algorithm, true, js.Array("sign", "verify")).toFuture
      publicKey <- GlobalCrypto.subtle.exportKey("spki", pair.publicKey).toFuture
      privateKey <- GlobalCrypto.subtle.exportKey("pkcs8", pair.privateKey).toFuture
    } yield {
      val lines = encode(new Uint8Array(publicKey)).grouped(64).mkString("\n")
      KeyText(s"-----BEGIN PUBLIC KEY-----\n$lines\n-----END PUBLIC KEY-----\n", encode(new Uint8Array(privateKey)))
    }
  }

  /**
    * SHA-256のbase64を求めます
    *
    * @param text 文字列
    * @return base64
    */
  def digest(text: String): Future[String] =
    GlobalCrypto.subtle.digest("SHA-256", new TextEncoder().encode(text)).toFuture.map(buffer => encode(new Uint8Array(buffer)))

  /**
    * 要求に付けるヘッダーを作ります
    *
    * @param keyId 鍵URI
    * @param privateKey 秘密鍵（PKCS#8のbase64）
    * @param method HTTPメソッド
    * @param host 要求先のホスト名
    * @param path クエリを含むパス
    * @param body 本文
    * @return Date、Digest（本文があるとき）、Signatureのヘッダー
    */
  def signedHeaders(
      keyId: String,
      privateKey: String,
      method: String,
      host: String,
      path: String,
      body: Option[String]
  ): Future[Seq[(String, String)]] = {
    val date = new js.Date().toUTCString()
    for {
      digests <- body.fold(Future.successful(List.empty[(String, String)]))(text => digest(text).map(v => List("Digest" -> s"SHA-256=$v")))
      signed = List("Date" -> date) ++ digests
      lines = List(HttpSignature.targetLine(method, path), s"host: $host") ++ signed.map((name, value) => s"${name.toLowerCase}: $value")
      key <- GlobalCrypto.subtle.importKey("pkcs8", decode(privateKey), parameters, false, js.Array("sign")).toFuture
      signature <- GlobalCrypto.subtle.sign(Algorithm, key, new TextEncoder().encode(lines.mkString("\n"))).toFuture
    } yield {
      val names = (List("(request-target)", "host") ++ signed.map((name, _) => name.toLowerCase)).mkString(" ")
      val value =
        s"""keyId="$keyId",algorithm="rsa-sha256",headers="$names",signature="${encode(new Uint8Array(signature))}""""
      ("Signature" -> value) :: signed
    }
  }

  /**
    * 署名を検証します
    *
    * 読めない鍵や署名ではfalse
    *
    * @param publicKey 公開鍵（PEM）
    * @param signature 署名（base64）
    * @param text 署名の対象
    * @return 署名が正しいか
    */
  def verify(publicKey: String, signature: String, text: String): Future[Boolean] = Future.unit.flatMap { _ =>
    val spki = decode(publicKey.replaceAll("-----[A-Z ]+-----", ""))
    for {
      key <- GlobalCrypto.subtle.importKey("spki", spki, parameters, false, js.Array("verify")).toFuture
      valid <- GlobalCrypto.subtle.verify(Algorithm, key, decode(signature), new TextEncoder().encode(text)).toFuture
    } yield valid
  }.recover { case NonFatal(_) => false }

  private def parameters: js.Object = js.Dynamic.literal(name = Algorithm, hash = "SHA-256")

  private def encode(bytes: Uint8Array): String = GlobalBtoa((0 until bytes.length).map(index => (bytes(index) & 0xff).toChar).mkString)

  private def decode(text: String): Uint8Array = {
    val binary = GlobalAtob(text.replaceAll("\\s", ""))
    val bytes = new Uint8Array(binary.length)
    (0 until binary.length).foreach(index => bytes(index) = binary.charAt(index).toShort)
    bytes
  }
}
