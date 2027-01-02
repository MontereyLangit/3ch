package io._3ch.ch3.model.federation

import scala.scalajs.js

/**
  * 署名を検証する要求
  *
  * @param method HTTPメソッド
  * @param path クエリを含むパス
  * @param header ヘッダーの値の取得（ヘッダー名は小文字）
  * @param body 本文
  */
final case class SignedRequest(method: String, path: String, header: String => Option[String], body: String)

/**
  * 要求を受け付けない理由
  *
  * @param code ログに残す値
  */
enum SignatureRejection(val code: String) {

  /** 署名が無いか、書式が不正か、必要なヘッダーに署名していない */
  case Malformed extends SignatureRejection("signature_malformed")

  /** 日時が現在から離れすぎている */
  case Expired extends SignatureRejection("signature_expired")

  /** 本文がDigestヘッダーと一致しない */
  case DigestMismatch extends SignatureRejection("digest_mismatch")

  /** 署名者の鍵を取得できない */
  case KeyUnavailable extends SignatureRejection("key_unavailable")

  /** 署名が鍵と一致しない */
  case Invalid extends SignatureRejection("signature_invalid")
}

/**
  * HTTP署名（draft-cavage-http-signatures）
  *
  * @param keyId 鍵URI
  * @param headers 署名したヘッダー名
  * @param signature 署名（base64）
  */
final case class HttpSignature(keyId: String, headers: Vector[String], signature: String) {

  /**
    * 署名の対象の文字列を組み立てます
    *
    * hostには受信したヘッダーではなく、このサイトの正規のホスト名を使う
    *
    * @param request 要求
    * @param host このサイトのホスト名
    * @return 署名の対象（署名したヘッダーが要求に無ければNone）
    */
  def signedText(request: SignedRequest, host: String): Option[String] = {
    val lines = headers.map {
      case "(request-target)" => Some(HttpSignature.targetLine(request.method, request.path))
      case "host"             => Some(s"host: $host")
      case name               => request.header(name).map(value => s"$name: $value")
    }
    Option.when(lines.forall(_.isDefined))(lines.flatten.mkString("\n"))
  }
}

object HttpSignature {

  /** 日時のずれとして許す時間（ミリ秒） */
  private val AllowedSkew = 3600000L

  /** 署名の対象に必ず含めるヘッダー */
  private val Required = Set("(request-target)", "host", "date", "digest")

  private val Field = """([a-zA-Z]+)="([^"]*)"""".r

  /**
    * Signatureヘッダーを読みます
    *
    * @param text Signatureヘッダーの値
    * @return 署名（必要なヘッダーに署名していなければNone）
    */
  def parse(text: String): Option[HttpSignature] = {
    val fields = Field.findAllMatchIn(text).map(found => found.group(1) -> found.group(2)).toMap
    for {
      keyId <- fields.get("keyId")
      signature <- fields.get("signature")
      headers <- fields.get("headers").map(_.toLowerCase.split(" ").toVector.filter(_.nonEmpty))
      if Required.subsetOf(headers.toSet)
      if fields.get("algorithm").forall(name => name == "rsa-sha256" || name == "hs2019")
    } yield HttpSignature(keyId, headers, signature)
  }

  /**
    * Dateヘッダーが現在に近いかを判定します
    *
    * @param date Dateヘッダーの値
    * @param now 現在時刻（Unixミリ秒）
    * @return 現在に近いか
    */
  def isFresh(date: String, now: Long): Boolean = {
    val time = js.Date.parse(date)
    !time.isNaN && math.abs(time - now) <= AllowedSkew
  }

  /**
    * 要求の対象を表す行を返します
    *
    * @param method HTTPメソッド
    * @param path クエリを含むパス
    * @return 署名の対象の1行
    */
  def targetLine(method: String, path: String): String = s"(request-target): ${method.toLowerCase} $path"
}
