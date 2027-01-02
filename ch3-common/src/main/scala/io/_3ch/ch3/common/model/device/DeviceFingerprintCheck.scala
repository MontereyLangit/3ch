package io._3ch.ch3.common.model.device

/**
  * 端末情報を受け付けない理由
  *
  * @param code ログに保存する値
  */
enum DeviceRejection(val code: String) {

  /** 実在しない組み合わせ */
  case Fingerprint extends DeviceRejection("device_inconsistent")

  /** 受信したヘッダーとの矛盾 */
  case DeclarationMismatch extends DeviceRejection("device_declaration_mismatch")
}

/**
  * 端末申告の実在しない組み合わせと、受信ヘッダーとの矛盾の照合
  */
object DeviceFingerprintCheck {

  /**
    * 端末申告を照合します
    *
    * 申告やヘッダーに無い項目は、その照合だけを飛ばす
    *
    * @param fingerprint 端末申告
    * @param hints 受信したClient Hints
    * @param headerUserAgent 受信したUser-Agent
    * @return 受け付けない理由
    */
  def check(fingerprint: ClientFingerprint, hints: ClientHints, headerUserAgent: String): Option[DeviceRejection] = {
    val declared = Some(fingerprint)
    if (DeviceInfo(fingerprint.os, fingerprint.os, fingerprint.webgl).isLogicalMismatched) Some(DeviceRejection.Fingerprint)
    else Option.when(
      hints.contradictionRule(declared, headerUserAgent).nonEmpty || ClientDeclarationCheck.userAgentMismatched(headerUserAgent, declared)
    )(DeviceRejection.DeclarationMismatch)
  }
}
