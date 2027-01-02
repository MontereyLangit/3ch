package io._3ch.ch3.common.model.device

/**
  * サーバーが受信した UA Client Hints
  *
  * @param platform OS名
  * @param platformVersion OSのバージョン
  * @param model 機種名
  * @param cpuArch CPUアーキテクチャ
  * @param mobile モバイル端末かどうか
  * @param mobileHeaderPresent 有効な ?0・?1 が届いたかどうか
  */
final case class ClientHints(
    platform: String = "",
    platformVersion: String = "",
    model: String = "",
    cpuArch: String = "",
    mobile: Boolean = false,
    mobileHeaderPresent: Boolean = false
) {

  /**
    * iOS または iPadOS を名乗っているかを判定します
    *
    * @return 名乗っているかどうか
    */
  def claimsIos: Boolean = Set("ios", "ipados").contains(DeviceText.lowercase(DeviceStrings.trim(platform)))

  /**
    * 申告と矛盾する最初の規則を返します
    *
    * platformが空なら判定しない
    * 比べる値が無い規則は飛ばす
    *
    * @param fingerprint 端末申告
    * @param headerUserAgent 申告UAが無い場合に使う受信User-Agent
    * @return 矛盾した規則
    */
  def contradictionRule(fingerprint: Option[ClientFingerprint], headerUserAgent: String = ""): Option[ClientHints.Rule] = {
    import ClientHints.Rule
    val platformLower = DeviceText.lowercase(DeviceStrings.trim(platform))
    val navigatorPlatform = fingerprint.fold("")(fp => DeviceText.lowercase(DeviceStrings.trim(fp.arch)))
    val declared = fingerprint.fold("")(fp => DeviceStrings.trim(fp.os))
    val userAgent = DeviceText.lowercase(if (declared.nonEmpty) declared else DeviceStrings.trim(headerUserAgent))
    val expectedPrefix = Map("windows" -> "win", "macos" -> "mac").get(platformLower)
    val markers = Map(
      "android" -> List("android"),
      "windows" -> List("windows"),
      "macos" -> List("mac os", "macintosh"),
      "linux" -> List("linux", "x11")
    ).get(platformLower)
    if (platformLower.isEmpty) None
    else if (navigatorPlatform.nonEmpty && !claimsIos && List("iphone", "ipad").exists(navigatorPlatform.contains)) Some(Rule.R4)
    else if (navigatorPlatform.nonEmpty && expectedPrefix.exists(prefix => !navigatorPlatform.startsWith(prefix))) Some(Rule.R5)
    else if (userAgent.nonEmpty && markers.exists(values => !values.exists(userAgent.contains))) Some(Rule.R6)
    else if (userAgent.nonEmpty && mobileHeaderPresent && mobile != userAgent.contains("mobile")) Some(Rule.R7)
    else None
  }
}

/**
  * ClientHintsの生成と、矛盾の規則
  */
object ClientHints {

  /**
    * 申告値と受信ヘッダが矛盾した規則
    */
  enum Rule { case R4, R5, R6, R7 }

  /**
    * 受信ヘッダの値からClientHintsを生成します
    *
    * 引用符と前後の空白は除く
    * mobile は ?0・?1 だけが有効
    *
    * @param platform platformのヘッダ値
    * @param platformVersion platformVersionのヘッダ値
    * @param model modelのヘッダ値
    * @param cpuArch CPUアーキテクチャのヘッダ値
    * @param mobile mobileのヘッダ値
    * @return ClientHints
    */
  def fromHeaders(platform: String, platformVersion: String, model: String, cpuArch: String, mobile: String): ClientHints = {
    def unquote(raw: String): String = {
      val value = DeviceStrings.trim(Option(raw).getOrElse(""))
      if (value.length >= 2 && value.head == '"' && value.last == '"') DeviceStrings.trim(value.substring(1, value.length - 1)) else value
    }
    val mobileValue = unquote(mobile)
    ClientHints(
      unquote(platform),
      unquote(platformVersion),
      unquote(model),
      unquote(cpuArch),
      mobileValue == "?1",
      mobileValue == "?1" || mobileValue == "?0"
    )
  }
}
