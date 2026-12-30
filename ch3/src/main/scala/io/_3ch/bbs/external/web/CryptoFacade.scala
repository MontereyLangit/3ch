package io._3ch.bbs.external.web

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSGlobal, JSName}
import scala.scalajs.js.typedarray.{ArrayBuffer, Uint8Array}

/**
 * TextEncoder / TextDecoder / crypto.subtle / btoa の手書きfacade。
 * `WebFacade.scala` と同じ方針（scalajs-dom不使用、必要なメンバだけを`@JSGlobal`で直接宣言）。
 * Cloudflare Workers と Node（テスト実行環境）の両方にあるグローバル API。
 */
@js.native
@JSGlobal("TextEncoder")
class TextEncoder() extends js.Object {
  def encode(input: String): Uint8Array = js.native
}

@js.native
@JSGlobal("TextDecoder")
class TextDecoder(label: String = js.native) extends js.Object {
  def decode(input: Uint8Array): String = js.native
}

/** Web Crypto の鍵。中身は取り出せない */
@js.native
trait CryptoKey extends js.Object

@js.native
trait SubtleCrypto extends js.Object {

  /** バイト列の鍵を読み込む */
  def importKey(
      format: String,
      keyData: Uint8Array,
      algorithm: js.Object,
      extractable: Boolean,
      keyUsages: js.Array[String]
  ): js.Promise[CryptoKey] = js.native

  /** JWK形式の鍵を読み込む */
  @JSName("importKey")
  def importJwk(
      format: String,
      keyData: js.Object,
      algorithm: js.Object,
      extractable: Boolean,
      keyUsages: js.Array[String]
  ): js.Promise[CryptoKey] = js.native
  def verify(algorithm: String, key: CryptoKey, signature: Uint8Array, data: Uint8Array): js.Promise[Boolean] = js.native
  def sign(algorithm: String, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native
  def encrypt(algorithm: js.Object, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native
  def decrypt(algorithm: js.Object, key: CryptoKey, data: Uint8Array): js.Promise[ArrayBuffer] = js.native
  def digest(algorithm: String, data: Uint8Array): js.Promise[ArrayBuffer] = js.native
}

@js.native
trait CryptoFacade extends js.Object {
  val subtle: SubtleCrypto = js.native
  def getRandomValues(array: Uint8Array): Uint8Array = js.native
  def randomUUID(): String = js.native
}

@js.native
@JSGlobal("crypto")
object GlobalCrypto extends CryptoFacade

@js.native
@JSGlobal("atob")
object GlobalAtob extends js.Object {
  def apply(data: String): String = js.native
}

@js.native
@JSGlobal("btoa")
object GlobalBtoa extends js.Object {
  def apply(data: String): String = js.native
}
