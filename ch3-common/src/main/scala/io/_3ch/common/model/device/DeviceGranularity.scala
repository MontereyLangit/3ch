package io._3ch.common.model.device

/**
  * 端末ハッシュが共有される範囲
  *
  * 粒度にかかわらず、規制の照合には使う
  */
enum DeviceGranularity(val code: Char) {

  /** 個体に近い */
  case Personal extends DeviceGranularity('p')

  /** 同じ機種の端末で共有される */
  case Class extends DeviceGranularity('g')

  /** 判定できない */
  case Unknown extends DeviceGranularity('u')
}

object DeviceGranularity {

  /**
    * Apple GPUとタッチを先に見て、次にヒントと申告UAから共有範囲を判定する
    */
  def detect(fingerprint: Option[ClientFingerprint], hints: ClientHints = ClientHints()): DeviceGranularity = {
    val fp = fingerprint.getOrElse(ClientFingerprint())
    val ua = DeviceText.lowercase(DeviceStrings.trim(fp.os))
    val renderer = DeviceText.lowercase(DeviceStrings.trim(fp.webgl))
    val appleGpu = renderer.contains("apple")
    val claimsIos = List("iphone", "ipad", "ipod").exists(ua.contains) ||
      (fp.touch && List("macintosh", "mac os x").exists(ua.contains))
    if (appleGpu && fp.touch) DeviceGranularity.Class
    else if (hints.platform.nonEmpty && !hints.claimsIos) DeviceGranularity.Personal
    else if (claimsIos) {
      if (renderer.nonEmpty && !appleGpu) DeviceGranularity.Personal else DeviceGranularity.Class
    } else if (ua.isEmpty) DeviceGranularity.Unknown
    else DeviceGranularity.Personal
  }
}
