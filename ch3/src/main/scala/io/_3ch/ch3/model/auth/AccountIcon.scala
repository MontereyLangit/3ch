package io._3ch.ch3.model.auth

import java.util.Base64
import scala.util.Try

/**
  * アカウントのアイコンの画像
  *
  * @param png PNGの内容
  */
final case class AccountIcon private (png: Array[Byte])

object AccountIcon {

  /** 縦と横の最大の画素数 */
  val MaxSize = 256

  /** 最大のバイト数 */
  val MaxLength: Int = 300 * 1024

  private val Signature = Vector(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
  private val Name = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"

  /**
    * base64のPNGを読みます
    *
    * 外部サーバに公開するので、大きさの分かるPNGだけを受け付ける
    *
    * @param value base64
    * @return 画像（PNGでないか、大きすぎればNone）
    */
  def parse(value: String): Option[AccountIcon] =
    Option.when(value.length <= MaxLength * 4 / 3 + 4)(value).flatMap(text => Try(Base64.getDecoder.decode(text)).toOption)
      .filter(bytes => bytes.length > 24 && bytes.length <= MaxLength && isPng(bytes)).map(AccountIcon(_))

  /**
    * 公開するURLに使う名前の形かを判定します
    *
    * @param name 名前
    * @return 名前の形か
    */
  def isName(name: String): Boolean = name.matches(Name)

  /**
    * 公開するパスを返します
    *
    * @param name 名前
    * @return / で始まるパス
    */
  def path(name: String): String = s"/auth/icon/$name/"

  private def isPng(bytes: Array[Byte]): Boolean = {
    def number(at: Int): Long = bytes.slice(at, at + 4).foldLeft(0L)((value, byte) => (value << 8) | (byte & 0xff))
    def fits(size: Long): Boolean = size > 0 && size <= MaxSize
    bytes.take(8).map(_ & 0xff).toVector == Signature && bytes.slice(12, 16).map(_.toChar).mkString == "IHDR" && fits(number(16)) &&
    fits(number(20))
  }
}
