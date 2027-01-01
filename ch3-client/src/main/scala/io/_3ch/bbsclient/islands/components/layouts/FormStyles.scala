package io._3ch.bbsclient.islands.components.layouts

/**
  * 入力欄と送信ボタンのクラス
  */
private[islands] object FormStyles {

  /** 設定などの入力欄（細い枠と小さい角丸） */
  val FieldClass: String = "rounded-[4px] border border-[#d1d1d1] px-2.5 pt-1.5 pb-[7px] focus:border-[#9b4dca] focus:outline-none"

  /** 書き込みの送信ボタン */
  val SubmitClass: String =
    """rounded-[4px] border border-[#647192] bg-[#647192] px-3 py-1.5 font-bold tracking-[1px] text-white hover:border-[#606c76]
      | hover:bg-[#606c76] disabled:cursor-wait disabled:opacity-50""".stripMargin.replace("\n", "")
}
