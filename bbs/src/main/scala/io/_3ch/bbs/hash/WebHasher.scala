package io._3ch.bbs.hash

import io._3ch.bbs.service.posting.ports.Hasher

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Web Crypto による投稿処理のハッシュ */
object WebHasher extends Hasher {
  def sha1Base64(value: String): Future[String] = WebHash.sha1Base64(value).toFuture
  def sha256Hex(value: String): Future[String] = WebHash.hash("SHA-256", value).toFuture
  def hmacSha256Hex(key: String, message: String): Future[String] =
    AuthHmac.fullHex(key, message).map(_.getOrElse(throw new IllegalStateException("HMAC-SHA-256 failed")))
}
