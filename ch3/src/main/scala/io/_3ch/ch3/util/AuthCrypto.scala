package io._3ch.ch3.util

import io._3ch.ch3.external.web.{CryptoKey, GlobalAtob, GlobalBtoa, GlobalCrypto, TextDecoder, TextEncoder}
import io._3ch.ch3.model.auth.{Credential, CredentialKind}

import scala.annotation.tailrec
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array
import scala.util.Try
import scala.util.control.NonFatal

/**
  * 認証で使う暗号処理
  *
  * 鍵は用途ごとにAUTH_SECRETから導出するので、ある用途の値を別の用途で使うことはできない
  *
  * @param secret 秘密鍵（AUTH_SECRET）
  */
final class AuthCrypto(secret: String) {
  import AuthCrypto.*

  /**
    * セッションや専ブラトークンの資格情報を発行します
    *
    * 値は内部アカウントIDを暗号化したもので、利用者からは読み取れない
    * UUIDでないアカウントIDではFutureの失敗
    *
    * @param kind 種類
    * @param accountId 内部アカウントID
    * @return 資格情報
    */
  def issueCredential(kind: CredentialKind, accountId: String): Future[Credential] =
    uuidBytes(accountId).fold(Future.failed(new IllegalArgumentException("account id must be a UUID"))) { bytes =>
      for {
        value <- encrypt(kind.code, bytes)
        hash <- WebHasher.sha256Hex(value)
      } yield Credential(accountId, value, hash)
    }

  /**
    * 資格情報の値を検証し、アカウントを特定します
    *
    * 改竄された値、別の種類の値、別の鍵で作った値はNone
    *
    * @param kind 種類
    * @param value 利用者から受け取った値
    * @return 資格情報
    */
  def readCredential(kind: CredentialKind, value: String): Future[Option[Credential]] =
    if (value.length != CredentialLength) Future.successful(None)
    else decrypt(kind.code, value).flatMap(_.flatMap(uuidText).fold(Future.successful(Option.empty[Credential])) { accountId =>
      WebHasher.sha256Hex(value).map(hash => Some(Credential(accountId, value, hash)))
    })

  /**
    * 文字列を暗号化します
    *
    * @param purpose 用途
    * @param text 文字列
    * @return 暗号化した値（base64url）
    */
  def seal(purpose: String, text: String): Future[String] = encrypt(purpose, new TextEncoder().encode(text))

  /**
    * 暗号化した文字列を戻します
    *
    * 改竄された値、別の用途の値、長すぎる値はNone
    *
    * @param purpose 用途
    * @param value 暗号化した値
    * @return 元の文字列
    */
  def open(purpose: String, value: String): Future[Option[String]] =
    if (value.length > MaxSealedLength) Future.successful(None)
    else decrypt(purpose, value).map(_.map(new TextDecoder("utf-8").decode(_)))

  /**
    * 鍵付きハッシュを求めます
    *
    * @param purpose 用途
    * @param text 文字列
    * @return 16進の鍵付きハッシュ
    */
  def mac(purpose: String, text: String): Future[String] = hmac(s"mac:$purpose:$text").map { bytes =>
    (0 until bytes.length).map(index => Integer.toHexString(bytes(index) & 0xff | 0x100).substring(1)).mkString
  }

  private def hmac(text: String): Future[Uint8Array] = {
    val encoder = new TextEncoder()
    val algorithm = js.Dynamic.literal(name = "HMAC", hash = "SHA-256")
    for {
      key <- GlobalCrypto.subtle.importKey("raw", encoder.encode(secret), algorithm, false, js.Array("sign")).toFuture
      buffer <- GlobalCrypto.subtle.sign("HMAC", key, encoder.encode(text)).toFuture
    } yield new Uint8Array(buffer)
  }

  private def encryptionKey(purpose: String): Future[CryptoKey] = hmac(s"key:$purpose").flatMap { bytes =>
    GlobalCrypto.subtle.importKey("raw", bytes, js.Dynamic.literal(name = "AES-GCM"), false, js.Array("encrypt", "decrypt")).toFuture
  }

  private def encrypt(purpose: String, data: Uint8Array): Future[String] = {
    val iv = GlobalCrypto.getRandomValues(new Uint8Array(IvLength))
    for {
      key <- encryptionKey(purpose)
      buffer <- GlobalCrypto.subtle.encrypt(js.Dynamic.literal(name = "AES-GCM", iv = iv), key, data).toFuture
    } yield Base64Url.encode(iv) + Base64Url.encode(new Uint8Array(buffer))
  }

  /**
    * 暗号化した値を戻します
    *
    * 認証タグが合わなければ例外になるので、Noneに変える
    *
    * @param purpose 用途
    * @param value 暗号化した値
    * @return 元のバイト列
    */
  private def decrypt(purpose: String, value: String): Future[Option[Uint8Array]] =
    Base64Url.decode(value.take(IvTextLength)).zip(Base64Url.decode(value.drop(IvTextLength)))
      .filter { case (iv, _) => iv.length == IvLength }
      .fold(Future.successful(Option.empty[Uint8Array])) { case (iv, data) =>
        encryptionKey(purpose).flatMap { key =>
          GlobalCrypto.subtle.decrypt(js.Dynamic.literal(name = "AES-GCM", iv = iv), key, data).toFuture
            .map(buffer => Option(new Uint8Array(buffer)))
            .recover { case NonFatal(_) => None }
        }
      }
}

/**
  * IDと乱数の生成など、秘密鍵を使わない暗号処理
  */
object AuthCrypto {

  /** AES-GCMの初期化ベクトルのバイト数 */
  private val IvLength = 12

  /** 初期化ベクトルをbase64urlにした文字数 */
  private val IvTextLength = 16

  /** 資格情報の値の文字数（初期化ベクトル、UUIDの16バイト、認証タグの16バイト） */
  private val CredentialLength = 59

  /** 暗号化した文字列として受け付ける最大の文字数 */
  private val MaxSealedLength = 4096

  /**
    * 推測できないIDを作ります
    *
    * @return UUID
    */
  def randomId(): String = GlobalCrypto.randomUUID()

  /**
    * 推測できない数字の列を作ります
    *
    * @param length 桁数
    * @return 数字の列
    */
  @tailrec
  def randomDigits(length: Int): String = {
    // 250以上を捨てて残りの個数を10の倍数にし、どの数字も同じ確率で出るようにする
    val bytes = GlobalCrypto.getRandomValues(new Uint8Array(length * 2))
    val digits = (0 until bytes.length).map(bytes(_).toInt).filter(_ < 250).map(value => (value % 10).toString).mkString.take(length)
    if (digits.length == length) digits else randomDigits(length)
  }

  /**
    * PKCEのcode_challenge（S256）を求めます
    *
    * @param verifier code_verifier
    * @return code_challenge
    */
  def codeChallenge(verifier: String): Future[String] =
    GlobalCrypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier)).toFuture.map(digest =>
      Base64Url.encode(new Uint8Array(digest))
    )

  private def uuidBytes(id: String): Option[Uint8Array] =
    Option.when(id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
      val hex = id.replace("-", "")
      val bytes = new Uint8Array(16)
      (0 until 16).foreach(index => bytes(index) = Integer.parseInt(hex.substring(index * 2, index * 2 + 2), 16).toShort)
      bytes
    }

  private def uuidText(bytes: Uint8Array): Option[String] = Option.when(bytes.length == 16) {
    val hex = (0 until 16).map(index => Integer.toHexString(bytes(index) & 0xff | 0x100).substring(1)).mkString
    Seq(hex.substring(0, 8), hex.substring(8, 12), hex.substring(12, 16), hex.substring(16, 20), hex.substring(20)).mkString("-")
  }
}

/**
  * パディングなしのbase64url
  */
object Base64Url {

  /**
    * バイト列を文字列にします
    *
    * @param bytes バイト列
    * @return base64url
    */
  def encode(bytes: Uint8Array): String =
    GlobalBtoa((0 until bytes.length).map(index => (bytes(index) & 0xff).toChar).mkString).replace(
      '+',
      '-'
    ).replace('/', '_').replace("=", "")

  /**
    * 文字列をバイト列に戻します
    *
    * @param text base64url
    * @return バイト列
    */
  def decode(text: String): Option[Uint8Array] =
    if (!text.matches("[A-Za-z0-9_-]*") || text.length % 4 == 1) None
    else Try {
      val binary = GlobalAtob(text.replace('-', '+').replace('_', '/') + "=" * ((4 - text.length % 4) % 4))
      val bytes = new Uint8Array(binary.length)
      (0 until binary.length).foreach(index => bytes(index) = binary.charAt(index).toShort)
      bytes
    }.toOption
}
