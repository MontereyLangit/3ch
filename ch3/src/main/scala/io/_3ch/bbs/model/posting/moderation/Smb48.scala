package io._3ch.bbs.model.posting.moderation

/**
  * アカウントごとの投稿間隔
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
}
