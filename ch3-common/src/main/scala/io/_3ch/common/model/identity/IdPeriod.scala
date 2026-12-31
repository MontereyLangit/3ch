package io._3ch.common.model.identity

import io._3ch.common.model.BbsSettings

/**
  * IDと識別子が変わらない期間
  *
  * @param days 日数
  * @param index 期間の番号
  */
final case class IdPeriod(days: Int, index: Long) {

  /**
    * 次の期間が始まる日の番号を返します
    *
    * @return 日の番号
    */
  def endDay: Long = (index + 1) * days

  /**
    * ハッシュの入力に使う文字列を返します
    *
    * @return 日数と番号
    */
  def label: String = s"$days:$index"
}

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
    * 投稿日時を含む期間を返します
    *
    * 日本時間の0時で区切る。IDを出さない設定では1日ごと
    *
    * @param settings 板設定かスレ設定
    * @param epochSeconds 投稿日時（Unix秒）
    * @return 期間
    */
  def at(settings: BbsSettings, epochSeconds: Long): IdPeriod = {
    val length = days(settings).getOrElse(1)
    IdPeriod(length, Math.floorDiv(day(epochSeconds), length.toLong))
  }

  /**
    * 日本時間の日の番号を返します
    *
    * @param epochSeconds 日時（Unix秒）
    * @return 日の番号
    */
  def day(epochSeconds: Long): Long = Math.floorDiv(epochSeconds + 32400L, 86400L)
}
