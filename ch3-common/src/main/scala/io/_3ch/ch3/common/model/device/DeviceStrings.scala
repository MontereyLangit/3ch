package io._3ch.ch3.common.model.device

/**
  * 端末情報の前後の空白の除去
  *
  * 空白とみなす文字は原本の Kotlin 2.3.21 と同じ
  */
private[device] object DeviceStrings {
  private def whitespace(c: Char): Boolean =
    (c >= '\t' && c <= '\r') ||
      (c >= '\u001c' && c <= ' ') || c == '\u00a0' || c == '\u1680' ||
      (c >= '\u2000' && c <= '\u200a') || c == '\u2028' || c == '\u2029' || c == '\u202f' || c == '\u205f' || c == '\u3000'

  /**
    * 前後の空白を取り除きます
    *
    * @param value 文字列
    * @return 前後の空白を除いた文字列
    */
  def trim(value: String): String = {
    val start = value.indexWhere(c => !whitespace(c))
    if (start < 0) "" else value.substring(start, value.lastIndexWhere(c => !whitespace(c)) + 1)
  }
}
