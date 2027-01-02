package io._3ch.ch3.common.model

/**
  * スレッド
  *
  * @param url スレッドのURL
  * @param title スレッドタイトル
  * @param count レス数
  * @param postedAt 最終書き込み時刻（Unixミリ秒）
  */
final case class MenuThread(url: String, title: String, count: Int, postedAt: Double)

/**
  * 右サイドバーのスレッド
  *
  * @param trending 勢いの強い順のスレッド
  * @param recent 更新の新しい順のスレッド
  */
final case class MenuThreads(trending: List[MenuThread], recent: List[MenuThread])
