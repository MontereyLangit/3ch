package io._3ch.ch3.common.model.device

/**
  * 端末の8軸と受信した機種名から作る18桁ハッシュ
  *
  * 各軸を2桁にしてつなぐ
  * OS・RAMは含めない
  */
object DeviceFingerprintHasher {

  /** ハッシュの桁数 */
  final val Length: Int = 18

  /** 軸が欠けているかの比較に使う既定値 */
  private val Missing = ClientFingerprint()

  /**
    * 端末申告からハッシュを作ります
    *
    * 申告が無いか、申告の8軸がすべて欠けていれば空文字列
    * 機種名だけではハッシュを作らない
    *
    * @param fingerprint 端末申告
    * @param model 受信した機種名
    * @return ハッシュ
    */
  def hash(fingerprint: Option[ClientFingerprint], model: String = ""): String = fingerprint.fold("")(hash(_, model))

  /**
    * 機種名なしでハッシュを作ります
    *
    * 欠けた軸は既定値のまま使う
    * 8軸がすべて欠けていれば空文字列
    *
    * @param fingerprint 端末申告
    * @return ハッシュ
    */
  def hash(fingerprint: ClientFingerprint): String = hash(fingerprint, "")

  /**
    * 受信した機種名を第9軸に加えてハッシュを作ります
    *
    * 機種名は前後の空白を除いて小文字にする
    * 申告の8軸がすべて欠けていれば空文字列
    *
    * @param fingerprint 端末申告
    * @param model 受信した機種名
    * @return ハッシュ
    */
  def hash(fingerprint: ClientFingerprint, model: String): String = {
    val fp = fingerprint
    val missing = fp.screen == Missing.screen && fp.dpr == Missing.dpr && fp.cores == Missing.cores &&
      fp.touch == Missing.touch && fp.colorDepth == Missing.colorDepth && fp.arch == Missing.arch &&
      fp.fonts == Missing.fonts && fp.webgl == Missing.webgl
    if (missing) ""
    else List(
      fp.screen,
      dprToken(fp.dpr),
      fp.cores.toString,
      fp.touch.toString,
      fp.colorDepth.toString,
      fp.arch,
      fp.fonts,
      fp.webgl,
      DeviceText.lowercase(DeviceStrings.trim(model))
    ).map(axis).mkString
  }

  private def dprToken(dpr: Double): String = {
    if (dpr.isNaN || dpr.isInfinity) "0"
    else {
      val rounded = math.floor(dpr * 100d + 0.5d)
      if (rounded >= Int.MaxValue.toDouble) Int.MaxValue.toString
      else if (rounded <= Int.MinValue.toDouble) Int.MinValue.toString
      else rounded.toInt.toString
    }
  }

  private def axis(value: String): String = {
    val hash = value.foldLeft(0x811c9dc5L) { (acc, char) => ((acc ^ char.toLong) * 0x01000193L) & 0xffffffffL }
    ("00000000" + java.lang.Long.toHexString(hash)).takeRight(8).take(2)
  }
}
