package io._3ch.bbs.handler.auth

import io._3ch.bbs.external.web.Request
import io._3ch.common.model.JsonObject
import io._3ch.bbs.model.auth.DeviceObservation
import io._3ch.common.model.device.{ClientFingerprint, ClientHints}

/**
  * 認証画面が送る端末情報の読み取り
  */
private[auth] object DeviceReport {

  /** 文字列の項目の最大の文字数 */
  private val MaxLength = 4096

  /** 数値の項目の最大値 */
  private val MaxNumber = 65535

  /**
    * 端末情報を読みます
    *
    * 無い項目は取得できなかったものとして扱う
    * Client Hintsは本文ではなく、受信したヘッダーから読む
    * 型の合わない項目も無いものとして扱う
    * 長さ、数値の範囲、画面サイズの書式のどれかが不正ならNone
    *
    * @param body 端末情報のJSON
    * @param request リクエスト
    * @return 端末情報
    */
  def read(body: JsonObject, request: Request): Option[DeviceObservation] = {
    def header(name: String): String = Option(request.headers.get(name)).getOrElse("")
    def text(name: String): Option[String] = Some(body.text(name).getOrElse("")).filter(_.length <= MaxLength)
    def number(name: String, default: Double): Option[Double] =
      Some(body.number(name).getOrElse(default)).filter(value => value >= 0 && value <= MaxNumber)
    for {
      os <- text("os")
      cores <- number("cores", 0)
      ram <- number("ram", 0)
      screen <- text("screen").filter(_.matches("([1-9][0-9]{0,4}x[1-9][0-9]{0,4})?"))
      dpr <- number("dpr", 1)
      colorDepth <- number("colorDepth", 24)
      webgl <- text("webgl")
      fonts <- text("fonts")
      arch <- text("arch")
    } yield DeviceObservation(
      ClientFingerprint(
        os,
        cores.toInt,
        ram.toInt,
        screen,
        dpr,
        colorDepth.toInt,
        webgl,
        fonts,
        body.boolean("touch").contains(true),
        arch
      ),
      ClientHints.fromHeaders(
        header("Sec-CH-UA-Platform"),
        header("Sec-CH-UA-Platform-Version"),
        header("Sec-CH-UA-Model"),
        header("Sec-CH-UA-Arch"),
        header("Sec-CH-UA-Mobile")
      )
    )
  }
}
