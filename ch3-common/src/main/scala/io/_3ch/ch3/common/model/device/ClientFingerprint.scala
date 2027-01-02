package io._3ch.ch3.common.model.device

/**
  * 認証画面で採取した端末情報
  *
  * 取得できない項目は既定値
  *
  * @param os 申告UA（navigator.userAgent）
  * @param cores 論理コア数
  * @param ram メモリ量（navigator.deviceMemory）
  * @param screen 画面の「幅x高さ」
  * @param dpr devicePixelRatio
  * @param colorDepth 色深度
  * @param webgl WebGLのレンダラー名
  * @param fonts 候補フォントの有無を0と1で並べた文字列
  * @param touch タッチ対応の有無
  * @param arch navigator.platform
  */
final case class ClientFingerprint(
    os: String = "",
    cores: Int = 0,
    ram: Int = 0,
    screen: String = "",
    dpr: Double = 1d,
    colorDepth: Int = 24,
    webgl: String = "",
    fonts: String = "",
    touch: Boolean = false,
    arch: String = ""
)
