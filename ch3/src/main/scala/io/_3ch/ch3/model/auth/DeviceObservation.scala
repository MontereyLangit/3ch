package io._3ch.ch3.model.auth

import io._3ch.ch3.model.entity.Device
import io._3ch.ch3.common.model.device.{
  ClientFingerprint, ClientHints, DeviceFingerprintCheck, DeviceFingerprintHasher, DeviceGranularity, DeviceRejection
}

/**
  * 認証画面が申告した端末情報と、サーバーが受信したClient Hints
  *
  * 信頼済みOAuthの経路では作らないこと
  *
  * @param fingerprint 端末情報の申告
  * @param hints 受信したClient Hints
  */
final case class DeviceObservation(fingerprint: ClientFingerprint, hints: ClientHints) {

  /**
    * 申告の矛盾を調べます
    *
    * @param userAgent 受信したUser-Agent
    * @return 受け付けない理由
    */
  def check(userAgent: String): Option[DeviceRejection] = DeviceFingerprintCheck.check(fingerprint, hints, userAgent)

  /**
    * 保存する端末を作ります
    *
    * 端末を見分ける項目がすべて欠けていればNone
    *
    * @param id 端末ID
    * @param now 現在時刻（Unixミリ秒）
    * @return 端末
    */
  def toDevice(id: String, now: Long): Option[Device] = {
    def text(value: String): Option[String] = Some(value).filter(_.nonEmpty)
    val screen = fingerprint.screen.split("x").toVector.flatMap(_.toIntOption).filter(_ > 0)
    val hash = DeviceFingerprintHasher.hash(fingerprint, hints.model)
    Option.when(hash.nonEmpty)(Device(
      id,
      s"${DeviceGranularity.detect(Some(fingerprint), hints).code}$hash",
      text(fingerprint.arch).orElse(text(hints.platform)),
      text(hints.cpuArch),
      Some(fingerprint.cores).filter(_ > 0),
      screen.headOption,
      screen.lift(1),
      now
    ))
  }

  /**
    * 端末の情報がほぼ1台を指すかを判定します
    *
    * 同じ機種で共有される情報なら、複数のアカウントがあっても不正とは限らない
    *
    * @return ほぼ1台を指すか
    */
  def isPersonal: Boolean = DeviceGranularity.detect(Some(fingerprint), hints) == DeviceGranularity.Personal
}
