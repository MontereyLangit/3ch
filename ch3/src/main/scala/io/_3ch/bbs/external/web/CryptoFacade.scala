package io._3ch.bbs.external.web

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSGlobal, JSName}
import scala.scalajs.js.typedarray.{ArrayBuffer, Uint8Array}

/**
  * TextEncoderのfacade
  *
  * このファイルには TextEncoder / TextDecoder / crypto / atob / btoa の手書きfacadeを置く
  * `WebFacade.scala` と同じ方針で、scalajs-domを使わず、必要なメンバだけを`@JSGlobal`で直接宣言する
  * いずれも Cloudflare Workers と Node（テスト実行環境）の両方にあるグローバル API
  */
@js.native
@JSGlobal("TextEncoder")
class TextEncoder extends js.Object {

  /**
    * 文字列をUTF-8のバイト列にします
    *
    * @param input 文字列
    * @return バイト列
    */
  def encode(input: String): Uint8Array = js.native
}

/**
  * TextDecoderのfacade
  *
  * @param label 文字コードの名前
  */
@js.native
@JSGlobal("TextDecoder")
class TextDecoder(label: String = js.native) extends js.Object {

  /**
    * バイト列を文字列にします
    *
    * @param input バイト列
    * @return 文字列
    */
  def decode(input: Uint8Array): String = js.native
}

/**
  * Web Crypto の鍵
  *
  * 中身は取り出せない
  */
@js.native
trait CryptoKey extends js.Object

/**
  * Web Crypto の鍵の組
  */
@js.native
trait CryptoKeyPair extends js.Object {

  /** 公開鍵 */
  val publicKey: CryptoKey = js.native

  /** 秘密鍵 */
  val privateKey: CryptoKey = js.native
}

/**
  * `crypto.subtle` のfacade
  */
@js.native
trait SubtleCrypto extends js.Object {

  /**
    * 公開鍵と秘密鍵の組を作ります
    *
    * @param algorithm アルゴリズム
    * @param extractable 鍵を取り出せるようにするか
    * @param keyUsages 鍵の用途
    * @return Promise(鍵の組)
    */
  def generateKey(algorithm: js.Object, extractable: Boolean, keyUsages: js.Array[String]): js.Promise[CryptoKeyPair] = js.native

  /**
    * 鍵をバイト列で取り出します
    *
    * @param format 鍵の形式
    * @param key 鍵
    * @return Promise(鍵のバイト列)
    */
  def exportKey(format: String, key: CryptoKey): js.Promise[ArrayBuffer] = js.native

  /**
    * バイト列の鍵を読み込みます
    *
    * @param format 鍵の形式
    * @param keyData 鍵のバイト列
    * @param algorithm アルゴリズム
    * @param extractable 鍵を取り出せるようにするか
    * @param keyUsages 鍵の用途
    * @return Promise(鍵)
    */
  def importKey(
      format: String,
      keyData: Uint8Array,
      algorithm: js.Object,
      extractable: Boolean,
      keyUsages: js.Array[String]
  ): js.Promise[CryptoKey] = js.native

  /**
    * JWK形式の鍵を読み込みます
    *
    * @param format 鍵の形式
    * @param keyData JWK
    * @param algorithm アルゴリズム
    * @param extractable 鍵を取り出せるようにするか
    * @param keyUsages 鍵の用途
    * @return Promise(鍵)
    */
  @JSName("importKey")
  def importJwk(
      format: String,
      keyData: js.Object,
      algorithm: js.Object,
      extractable: Boolean,
      keyUsages: js.Array[String]
  ): js.Promise[CryptoKey] = js.native

  /**
    * 署名を検証します
    *
    * @param algorithm アルゴリズム
    * @param key 検証に使う鍵
    * @param signature 署名
    * @param data 署名されたデータ
    * @return Promise(署名が正しいか)
    */
  def verify(algorithm: String, key: CryptoKey, signature: Uint8Array, data: Uint8Array): js.Promise[Boolean] = js.native

  /**
    * データに署名します
    *
    * @param algorithm アルゴリズム
    * @param key 署名に使う鍵
    * @param data データ
    * @return Promise(署名)
    */
  def sign(algorithm: String, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native

  /**
    * データを暗号化します
    *
    * @param algorithm アルゴリズム
    * @param key 鍵
    * @param data 平文
    * @return Promise(暗号文)
    */
  def encrypt(algorithm: js.Object, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native

  /**
    * データを復号します
    *
    * @param algorithm アルゴリズム
    * @param key 鍵
    * @param data 暗号文
    * @return Promise(平文)
    */
  def decrypt(algorithm: js.Object, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native

  /**
    * ハッシュ値を求めます
    *
    * @param algorithm アルゴリズム
    * @param data データ
    * @return Promise(ハッシュ値)
    */
  def digest(algorithm: String, data: Uint8Array): js.Promise[ArrayBuffer] = js.native
}

/**
  * `crypto` のfacade
  */
@js.native
trait CryptoFacade extends js.Object {

  /** `crypto.subtle` */
  val subtle: SubtleCrypto = js.native

  /**
    * 配列を暗号用の乱数で埋めます
    *
    * @param array 配列
    * @return 引数の配列
    */
  def getRandomValues(array: Uint8Array): Uint8Array = js.native

  /**
    * ランダムなUUIDを作ります
    *
    * @return UUID
    */
  def randomUUID(): String = js.native
}

/**
  * グローバルの `crypto`
  */
@js.native
@JSGlobal("crypto")
object GlobalCrypto extends CryptoFacade

/**
  * グローバルの `atob`
  */
@js.native
@JSGlobal("atob")
object GlobalAtob extends js.Object {

  /**
    * base64を、1文字が1バイトの文字列に戻します
    *
    * @param data base64
    * @return 文字列
    */
  def apply(data: String): String = js.native
}

/**
  * グローバルの `btoa`
  */
@js.native
@JSGlobal("btoa")
object GlobalBtoa extends js.Object {

  /**
    * 1文字が1バイトの文字列をbase64にします
    *
    * @param data 文字列
    * @return base64
    */
  def apply(data: String): String = js.native
}
