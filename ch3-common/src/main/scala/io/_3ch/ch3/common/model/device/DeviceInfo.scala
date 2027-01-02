package io._3ch.ch3.common.model.device

/**
  * 申告された OS・端末区分・GPU の組み合わせ
  *
  * @param os OSを表す文字列
  * @param device 端末区分を表す文字列
  * @param webgl WebGLのレンダラー名
  */
final case class DeviceInfo(os: String = "", device: String = "", webgl: String = "") {

  /**
    * 実在しない組み合わせかを判定します
    *
    * Apple の OS と GeForce、携帯端末とデスクトップ GPU の組み合わせが該当
    *
    * @return 実在しないかどうか
    */
  def isLogicalMismatched: Boolean = {
    val osLower = DeviceText.lowercase(os)
    val renderer = DeviceText.lowercase(webgl)
    val deviceLower = DeviceText.lowercase(device)
    val appleOs = List("mac", "ios", "iphone", "ipad").exists(osLower.contains)
    val geforce = List("rtx", "gtx", "geforce").exists(renderer.contains)
    val mobile = List("mobile", "phone", "android", "iphone", "ipad").exists(deviceLower.contains)
    val desktopGpu = List("rtx", "gtx", "radeon rx", "intel(r) iris").exists(renderer.contains)
    (appleOs && geforce) || (mobile && desktopGpu)
  }
}
