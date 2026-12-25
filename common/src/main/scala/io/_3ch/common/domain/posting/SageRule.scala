package io._3ch.common.domain.posting

import io._3ch.common.text.JsNumber

/** 書き込みでスレを上げないか（sage）の判定 */
object SageRule {

  /**
    * 返信で、メール欄に sage があるか、key + forceSage（秒）を過ぎたか、実況（live）で roll（0 以上 1 未満）が 0.1 以上なら sage。
    * スレ立ては常に上げる
    */
  def sage(number: Int, mailSage: Boolean, key: String, unixtime: String, forceSage: Long, live: Boolean, roll: Double): Boolean =
    number >= 2 && (
      mailSage ||
        JsNumber.parseInt(key) + forceSage.toDouble < JsNumber.parseInt(unixtime) ||
        (live && roll * 10 >= 1)
    )
}
