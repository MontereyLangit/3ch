package io._3ch.common.domain.identity

/**
  * 識別子の部品が同じ値を保つ期間
  *
  * 日本時間で区切る
  * code を派生のメッセージに入れ、番号が同じでも種類の違う期間を別の値にする
  *
  * @param code 期間の種類
  */
enum IdentifierPeriod(val code: String) {
  case Day(day: Long) extends IdentifierPeriod("d")
  case Month(month: Long) extends IdentifierPeriod("m")
  case Reset(window: Long, seconds: Long) extends IdentifierPeriod(s"r$seconds")

  /** 期間の番号 */
  def index: Long = this match {
    case IdentifierPeriod.Day(day)         => day
    case IdentifierPeriod.Month(month)     => month
    case IdentifierPeriod.Reset(window, _) => window
  }
}

object IdentifierPeriod {

  private val JstOffsetSeconds: Long = 32400

  /**
    * 日本時間の暦日を返します
    *
    * @param unixtime UNIX 時刻の秒
    * @return 暦日
    */
  def dayOf(unixtime: Long): IdentifierPeriod = IdentifierPeriod.Day(Math.floorDiv(unixtime + JstOffsetSeconds, 86400L))

  /**
    * 日本時間の暦月を返します
    *
    * 番号は 年 × 12 ＋ (月 − 1)
    *
    * @param unixtime UNIX 時刻の秒
    * @return 暦月
    */
  def monthOf(unixtime: Long): IdentifierPeriod = {
    // 400 年周期を 3 月始まりで数える、グレゴリオ暦の日数から年月への変換
    val days = Math.floorDiv(unixtime + JstOffsetSeconds, 86400L) + 719468
    val era = Math.floorDiv(days, 146097L)
    val dayOfEra = days - era * 146097
    val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 - dayOfEra / 146096) / 365
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val shifted = (5 * dayOfYear + 2) / 153
    val month = if (shifted < 10) shifted + 3 else shifted - 9
    val year = yearOfEra + era * 400 + (if (month <= 2) 1 else 0)
    IdentifierPeriod.Month(year * 12 + month - 1)
  }

  /**
    * 日本時間で seconds ごとに区切った期間を返します
    *
    * @param unixtime UNIX 時刻の秒
    * @param seconds 周期の秒数
    * @return 期間
    */
  def resetOf(unixtime: Long, seconds: Long): IdentifierPeriod = {
    IdentifierPeriod.Reset(Math.floorDiv(unixtime + JstOffsetSeconds, seconds), seconds)
  }
}
