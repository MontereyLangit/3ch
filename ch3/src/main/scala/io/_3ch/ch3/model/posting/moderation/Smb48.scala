package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.model.posting.moderation.PostRateLimit.Entry

/**
  * SMB48の投稿量の設定
  *
  * timecountかtimecloseが0なら無効
  *
  * @param timecount 見る直近の書き込みの件数（補助規制の期間は、この数 × 1時間）
  * @param timeclose 拒否する件数
  * @param limitSeconds 見る期間（timecount_limit、秒）
  */
final case class Smb48Settings(timecount: Int, timeclose: Int, limitSeconds: Int) {

  /**
    * 投稿量を判定するかを返します
    *
    * @return 判定するかどうか
    */
  def isEnabled: Boolean = timecount > 0 && timeclose > 0

  /**
    * 補助規制の別リストに記録を残す秒数を返します
    *
    * @return timecount × 1時間
    */
  def recordSeconds: Int = timecount * 3600
}

/**
  * SMB48の投稿量と投稿間隔の判定
  */
object Smb48 {

  /**
    * 最後に成功した投稿からの待ち秒数を返します
    *
    * intervalSecondsが0以下なら無効
    * 端数の秒は切り上げ
    * 投稿できる場合はNone
    *
    * @param lastPosted AccountPostAudit.lastPosted（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @param intervalSeconds 投稿間隔（秒）
    * @return 残り秒数
    */
  def remaining(lastPosted: Option[Long], now: Long, intervalSeconds: Int): Option[Int] =
    lastPosted.filter(_ => intervalSeconds > 0).flatMap { previous =>
      val elapsed = (now - previous).max(0L)
      val duration = intervalSeconds.toLong * 1000L
      Option.when(elapsed < duration)(((duration - elapsed + 999L) / 1000L).toInt)
    }

  /**
    * 投稿量を判定します
    *
    * 直近の書き込みのうち本人の件数だけで timeclose に達すれば通常規制、別リストの件数を足して達すれば補助規制にする
    *
    * @param settings 投稿量の設定
    * @param history 新しい順に並べた全板の履歴
    * @param records 別リストのうち、投稿者とASNと都道府県の組が同じ記録の時刻（UNIX秒）
    * @param identity 投稿者の照合値
    * @param keys 照合キー
    * @param now 現在時刻（UNIX秒）
    * @return 拒否理由
    */
  def check(
      settings: Smb48Settings,
      history: Seq[Entry],
      records: Seq[Double],
      identity: PostRateIdentity,
      keys: Set[PostRateKey],
      now: Double
  ): Option[PostRateRejection] =
    if (!settings.isEnabled) None
    else {
      val window = recent(settings, history, now)
      val own = window.zipWithIndex.filter { case (entry, _) => entry.identity.sameAs(identity, keys) }
      val listed = active(settings, records, now)
      val excess = own.size + listed.size - settings.timeclose
      if (own.sizeIs >= settings.timeclose) Some(PostRateRejection.Caution(own.size))
      else Option.when(excess >= 0) {
        val elapsed = window.lastOption.fold(0.0)(now - _.timestampSeconds)
        // 期間が過ぎるか、後の書き込みに押し出されるか、早い方で数えなくなる
        val posts = own.map { case (entry, index) =>
          val expiry = entry.timestampSeconds + settings.limitSeconds - now
          if (elapsed > 0) math.min(expiry, (settings.timecount - index) * elapsed / window.size) else expiry
        }
        val releases = (posts ++ listed.map(_ + settings.recordSeconds - now)).sorted
        val wait = releases.drop(excess).headOption.fold(1)(seconds => math.ceil(seconds).toInt)
        PostRateRejection.Violation(own.size, listed.size, settings.timeclose, settings.timecount, wait.max(1).min(settings.recordSeconds))
      }
    }

  /**
    * CoPiPeの拒否理由を作ります
    *
    * @param settings 投稿量の設定
    * @param history 新しい順に並べた全板の履歴
    * @param records 別リストのうち、投稿者とASNと都道府県の組が同じ記録の時刻（UNIX秒）
    * @param identity 投稿者の照合値
    * @param keys 照合キー
    * @param last 同じ本文の最後の書き込み時刻（UNIX秒）
    * @param now 現在時刻（UNIX秒）
    * @return 拒否理由
    */
  def copied(
      settings: Smb48Settings,
      history: Seq[Entry],
      records: Seq[Double],
      identity: PostRateIdentity,
      keys: Set[PostRateKey],
      last: Double,
      now: Double
  ): PostRateRejection = PostRateRejection.Copied(
    recent(settings, history, now).count(_.identity.sameAs(identity, keys)),
    active(settings, records, now).size,
    settings.timeclose,
    Copipe.waitSeconds(math.round(last * 1000), math.round(now * 1000))
  )

  private def recent(settings: Smb48Settings, history: Seq[Entry], now: Double): Seq[Entry] =
    history.take(settings.timecount).filter(_.timestampSeconds >= now - settings.limitSeconds)

  private def active(settings: Smb48Settings, records: Seq[Double], now: Double): Seq[Double] =
    records.filter(_ > now - settings.recordSeconds)
}
