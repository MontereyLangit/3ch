package io._3ch.common.model.identity

import io._3ch.common.model.BbsSettings

/**
  * IDが変わる周期（BBS_ID）
  */
object IdPeriod {

  /** 既定の日数 */
  private val DefaultDays = 7

  /** 日数の上限（約10年） */
  private val MaxDays = 3650

  /**
    * 設定からIDを変える日数を読み取ります
    *
    * 未設定と不正な値は7日
    *
    * @param settings 板設定かスレ設定
    * @return 日数（IDを出さなければNone）
    */
  def days(settings: BbsSettings): Option[Int] = settings.orElse("BBS_ID", DefaultDays.toString) match {
    case "none" | "off" => None
    case value          =>
      val days = Option.when(value.matches("[0-9]+"))(value).flatMap(_.toIntOption).filter(_ <= MaxDays).getOrElse(DefaultDays)
      Option.when(days > 0)(days)
  }

  /**
    * 日本時間で days 日ごとに区切った期間の番号を返します
    *
    * @param epochSeconds 投稿日時（Unix秒）
    * @param days 日数（1以上）
    * @return 期間の番号
    */
  def window(epochSeconds: Long, days: Int): Long = Math.floorDiv(epochSeconds + 32400L, 86400L * days)
}
