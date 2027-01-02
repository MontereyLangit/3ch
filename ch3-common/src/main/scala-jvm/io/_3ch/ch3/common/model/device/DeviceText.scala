package io._3ch.ch3.common.model.device

/**
  * 端末情報の小文字化
  */
private[device] object DeviceText {

  /**
    * 実行環境の既定ロケールによらずに小文字化します
    *
    * @param value 文字列
    * @return 小文字にした文字列
    */
  def lowercase(value: String): String = value.toLowerCase(java.util.Locale.ROOT)
}
