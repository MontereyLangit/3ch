package io._3ch.ch3.common.model.device

/**
  * 受信したUAと、認証画面が申告したUAの照合
  */
object ClientDeclarationCheck {

  /**
    * 受信したUAと申告UAが食い違うかを判定します
    *
    * 前後の空白を除き、大小文字も区別して比べる
    * どちらかが欠けていれば矛盾とみなさない
    *
    * @param headerUserAgent 受信したUser-Agent
    * @param fingerprint 端末申告
    * @return 食い違いの有無
    */
  def userAgentMismatched(headerUserAgent: String, fingerprint: Option[ClientFingerprint]): Boolean = {
    val header = DeviceStrings.trim(Option(headerUserAgent).getOrElse(""))
    val declared = fingerprint.fold("")(fp => DeviceStrings.trim(fp.os))
    header.nonEmpty && declared.nonEmpty && header != declared
  }
}
