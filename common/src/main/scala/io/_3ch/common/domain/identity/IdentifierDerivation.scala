package io._3ch.common.domain.identity

import io._3ch.common.domain.BoardId

/**
  * 識別子の派生値の入力と文字への変換
  */
object IdentifierDerivation {

  private val Base62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
  private val Base64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

  /**
    * HMAC に渡すメッセージを作ります
    *
    * 属性、板、期間ごとに別の値にする
    * 値は最後に置き、長さを前置する
    *
    * @param attribute 属性の名前
    * @param board 板ID
    * @param period 期間
    * @param value 派生元の値
    * @return メッセージ
    */
  def message(attribute: String, board: BoardId, period: IdentifierPeriod, value: String): String = {
    s"3ch-slip/2|$attribute|${board.value}|${period.code}:${period.index}|${value.length}:$value"
  }

  /**
    * ハッシュの先頭 48 bit を 0 以上の数にします
    *
    * @param hex 16 進のハッシュ
    * @return 数
    */
  def index(hex: String): Long = java.lang.Long.parseLong(hex.take(12), 16)

  /**
    * ハッシュから英数字を作ります
    *
    * @param hex 16 進のハッシュ
    * @param length 文字数。ハッシュ 4 桁で 1 文字
    * @return 英数字
    */
  def base62(hex: String, length: Int): String = encode(Base62, hex, length)

  /**
    * ハッシュから Base64 の文字を作ります
    *
    * @param hex 16 進のハッシュ
    * @param length 文字数。ハッシュ 4 桁で 1 文字
    * @return Base64 の文字
    */
  def base64(hex: String, length: Int): String = encode(Base64, hex, length)

  private def encode(alphabet: String, hex: String, length: Int): String = {
    (0 until length).map(i => alphabet(Integer.parseInt(hex.substring(i * 4, i * 4 + 4), 16) % alphabet.length)).mkString
  }
}
