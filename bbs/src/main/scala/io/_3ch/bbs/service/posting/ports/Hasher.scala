package io._3ch.bbs.service.posting.ports

import scala.concurrent.Future

/** 投稿処理で使うハッシュ。Web Crypto で非同期 */
trait Hasher {

  /** SHA-1 の Base64 の先頭 27 文字 */
  def sha1Base64(value: String): Future[String]

  /** SHA-256 の 16 進 */
  def sha256Hex(value: String): Future[String]

  /**
    * HMAC-SHA-256 を 16 進で計算します
    *
    * 計算できなければ Future の失敗
    *
    * @param key 鍵。ログや応答に出さないこと
    * @param message メッセージ
    * @return 16 進の HMAC
    */
  def hmacSha256Hex(key: String, message: String): Future[String]
}
