package io._3ch.common.components

/**
  * 入力欄のクラス
  *
  * delightly-v2 と同じく、細い枠と小さい角丸にする
  */
object FormStyles {

  /** 入力欄の枠 */
  val FieldClass: String = "rounded-[4px] border border-[#d1d1d1] px-2.5 pt-1.5 pb-[7px] focus:border-[#9b4dca] focus:outline-none"

  /** 送信ボタン */
  val SubmitClass: String =
    """rounded-[4px] border border-[#647192] bg-[#647192] px-3 py-1.5 font-bold tracking-[1px] text-white hover:border-[#606c76]
      | hover:bg-[#606c76] disabled:cursor-wait disabled:opacity-50""".stripMargin.replace("\n", "")
}
