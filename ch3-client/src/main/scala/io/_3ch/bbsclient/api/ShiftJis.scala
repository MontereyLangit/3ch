package io._3ch.bbsclient.api

import scala.scalajs.js

/**
  * 専ブラ向けレスポンスの文字コード変換
  */
private[bbsclient] object ShiftJis {

  /**
    * Shift_JISのバイト列をデコードします
    *
    * @param buffer 受信したバイト列
    * @return デコードした文字列
    */
  def decode(buffer: js.Any): String = {
    val decoder = js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)("shift_jis")
    decoder.decode(buffer).asInstanceOf[String]
  }
}
