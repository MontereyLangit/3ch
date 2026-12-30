package io._3ch.bbs.model.posting

import io._3ch.bbs.model.entity.AccountExp
import io._3ch.common.model.BbsSettings

/** 投稿前の最低Lvと、成功投稿を記録した後の昇格条件 */
object PhoebeLevel {

  /** 不正な設定は全Lvを拒否する */
  def minimum(settings: BbsSettings): Int =
    settings.orElse("BBS_PHOEBE", "0").toIntOption.filter(n => n >= 0 && n <= 10).getOrElse(11)

  /** 板の最低Lvはスレ設定で緩めない */
  def required(board: BbsSettings, thread: BbsSettings): Int = minimum(board).max(minimum(thread))

  /** 同じLvでの経過時間と投稿数が共に閾値に達した場合だけ一段上げる */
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
