package io._3ch.ch3.model.posting

import io._3ch.ch3.model.entity.AccountExp
import io._3ch.ch3.common.model.BbsSettings

/**
  * 投稿に必要な最低Lvと、投稿に成功した後の昇格条件
  */
object PhoebeLevel {

  /**
    * 設定から最低Lvを読み取ります
    *
    * 設定が無ければ0
    * 不正な値は11にして、全Lvを拒否する
    *
    * @param settings 板設定かスレ設定
    * @return 最低Lv
    */
  def minimum(settings: BbsSettings): Int =
    settings.orElse("BBS_PHOEBE", "0").toIntOption.filter(n => n >= 0 && n <= 10).getOrElse(11)

  /**
    * 投稿に必要なLvを求めます
    *
    * 投稿前のスレ設定を優先し、未設定なら板の最低Lvを使う
    *
    * @param board 板設定
    * @param thread スレ設定
    * @return 必要なLv
    */
  def required(board: BbsSettings, thread: BbsSettings): Int =
    if (thread.get("BBS_PHOEBE").exists(_.nonEmpty)) minimum(thread) else minimum(board)

  /**
    * 昇格先のLvを求めます
    *
    * 同じLvでの経過時間と投稿数が共に閾値に達した場合だけ一段上げる
    *
    * @param lv 現在のLv
    * @param authenticated 認証手段を持つかどうか
    * @param verifiedEmail メールアドレスを確認したかどうか
    * @param exp 経験値
    * @param now 現在時刻（Unixミリ秒）
    * @return 昇格先のLv
    */
  def promotion(lv: Int, authenticated: Boolean, verifiedEmail: Boolean, exp: AccountExp, now: Long): Option[Int] = {
    val hours = lv match {
      case 0                                     => Some(23)
      case 1                                     => Some(529)
      case n if authenticated && n >= 3 && n < 9 => Some(23 * (if (verifiedEmail) n - 2 else 1 << (n - 3)))
      case _                                     => None
    }
    hours.filter(h => exp.postCount >= h && now - exp.lvStartedAt >= h * 3600000L).map(_ => lv + 1)
  }
}
