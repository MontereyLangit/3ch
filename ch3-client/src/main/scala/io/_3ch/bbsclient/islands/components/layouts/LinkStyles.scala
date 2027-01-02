package io._3ch.bbsclient.islands.components.layouts

/**
  * 複数の画面で使うリンクのクラス
  */
private[islands] object LinkStyles {

  /** 本文の操作に使うリンクとボタン */
  val LinkClass: String = "ml-2.5 text-[color:var(--link,#046abe)] underline max-md:in-[.feed]:py-1"

  /** 左メニューのリンクとボタン */
  val MenuItemClass: String = "block w-full pt-[.2rem] pr-[.1rem] pb-2 pl-[18px] text-left text-black hover:bg-[#f5f5f5]"
}
