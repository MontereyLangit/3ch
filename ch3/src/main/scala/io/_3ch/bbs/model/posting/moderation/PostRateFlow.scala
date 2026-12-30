package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.posting.moderation.PostRateLimit.Entry

/**
  * 連投規制の判定の流れ
  *
  * スレ単位の連投とコピペは返信だけを判定
  * 規制モードでは拒否または吸い込みにし、試行モードでは記録だけして保存する
  */
object PostRateFlow {

  /**
    * 投稿の扱い
    */
  enum Verdict {

    /**
      * 保存
      *
      * @param observed 試行モードで記録だけする判定
      */
    case Store(observed: Seq[PostRateFinding])

    /**
      * コピペの吸い込み
      *
      * 成功画面は返すが、datには残さない
      */
    case Swallow

    /**
      * 拒否
      *
      * @param rejection 連投規制の拒否理由
      */
    case Refuse(rejection: PostRateRejection)
  }

  /**
    * スレ単位、板単位、コピペの順に判定します
    *
    * 規制モードでは最初にあてはまる扱いを返す
    * 試行モードでは保存とし、あてはまったすべての判定を記録の対象にする
    *
    * @param check 判定に使う値と設定
    * @param thread スレの履歴（スレ立てなら空）
    * @param board 新しい順に並べた板の履歴
    * @param copipe コピペ吸い込みの対象かどうか（スレ立てなら偽）
    * @param now 現在時刻（UNIX秒）
    * @return 投稿の扱い
    */
  def judge(check: PostRateCheck, thread: Seq[Entry], board: Seq[Entry], copipe: Boolean, now: Double): Verdict = {
    val rejections = PostRateLimit.checkThread(check.thread, thread, check.identity, now).toList ++
      PostRateLimit.checkBoard(check.boardSettings, board, check.identity, now)
    if (!check.enforce) Verdict.Store(rejections.map(PostRateFinding.Rejected(_)) ++ Option.when(copipe)(PostRateFinding.Copipe))
    else rejections.headOption.map(Verdict.Refuse(_)).getOrElse(if (copipe) Verdict.Swallow else Verdict.Store(Nil))
  }
}
