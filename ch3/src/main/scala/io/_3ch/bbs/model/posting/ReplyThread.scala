package io._3ch.bbs.model.posting

import io._3ch.bbs.model.entity.ThreadState

/**
  * 返信先のスレッドの検査
  */
object ReplyThread {

  /**
    * 旧形式のログのパスを返します
    *
    * スレが無いときの文言に出す
    *
    * @param bbs 板ID
    * @param key スレッドキー
    * @return ログのパス
    */
  def logFile(bbs: String, key: String): String = s"$bbs/thread/${key.take(4)}/$key.cgi"

  /**
    * 返信先のスレッドがあり、書き込めるレス番号が残っているかを検査します
    *
    * @param thread 返信先のスレッド
    * @param bbs 板ID
    * @param key スレッドキー
    * @return 返信先のスレッド、または拒否理由
    */
  def open(thread: Option[ThreadSnapshot], bbs: String, key: String): Either[PostingError, ThreadSnapshot] =
    thread.filter(_.posts.nonEmpty).toRight(PostingError.ThreadMissing(logFile(bbs, key)))
      .filterOrElse(_.nextNumber <= ThreadState.MaxResNo, PostingError.ThreadFull)
}
