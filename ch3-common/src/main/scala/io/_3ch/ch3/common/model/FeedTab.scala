package io._3ch.ch3.common.model

/**
  * フィードのタブ
  *
  * @param value URLのtabに使う値
  * @param label 表示名
  */
enum FeedTab(val value: String, val label: String) {

  /** 掲載順 */
  case Latest extends FeedTab("latest", "最新スレッド")

  /** 既読後に新着があるスレ、未読、既読の順 */
  case Recommended extends FeedTab("recommended", "おすすめ")

  /** 勢い順 */
  case Trend extends FeedTab("trend", "トレンド")
}

/**
  * [[FeedTab]]の変換
  */
object FeedTab {

  /**
    * URLのtabの値に対応するタブを返します
    *
    * @param value tabの値
    * @return タブ（未知の値の場合はLatest）
    */
  def parse(value: String): FeedTab = FeedTab.values.find(_.value == value).getOrElse(Latest)
}
