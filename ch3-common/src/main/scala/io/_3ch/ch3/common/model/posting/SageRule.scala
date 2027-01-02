package io._3ch.ch3.common.model.posting

import io._3ch.ch3.common.model.BbsSettings
import io._3ch.ch3.common.util.JsNumber

/** 書き込みでスレを上げないか（sage）の判定 */
object SageRule {

  /**
    * 返信で、key + BBS_FORCE_SAGE の秒数を過ぎたか（0 なら見ない）、BBS_LIVE で roll（0 以上 1 未満）が 0.1 以上なら sage。
    * スレ立ては常に上げる。roll は BBS_LIVE の判定に進んだときだけ読む
    */
  def sage(number: Int, key: String, unixtime: String, settings: BbsSettings, roll: => Double): Boolean = {
    val limit = settings.int("BBS_FORCE_SAGE", "0")
    number >= 2 && (
      (limit > 0 && JsNumber.parseInt(key) + limit < JsNumber.parseInt(unixtime)) ||
        (settings.checked("BBS_LIVE") && roll * 10 >= 1)
    )
  }
}
