package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.posting.moderation.PostRateLimit.Entry

/** 連投規制を組み合わせて判定する処理。スレ単位の連投とコピペは返信だけを判定し、規制モードと試行モードで扱いを変える */
object PostRateFlow {

  /** 投稿の扱い */
  enum Verdict {

    /** 保存する。observed は試行モードで記録だけする判定 */
    case Store(observed: Seq[PostRateFinding])

    /** コピペとして吸い込む。成功画面は返すが dat には残さない */
    case Swallow

    /** 拒否する */
    case Refuse(rejection: PostRateRejection)
  }

  /**
    * スレ単位、板単位、コピペの順に判定します
    *
    * @param check 判定に使う値と設定
    * @param thread スレの履歴（スレ立てなら空）
    * @param board 新しい順に並べた板の履歴
    * @param copipe コピペ吸い込みの対象か（スレ立てなら偽）
    * @param now 現在時刻（UNIX秒）
    * @return 規制モードなら最初にあてはまる扱い、試行モードならすべての判定を記録する保存
    */
  def judge(check: PostRateCheck, thread: Seq[Entry], board: Seq[Entry], copipe: Boolean, now: Double): Verdict = {
    val rejections = PostRateLimit.checkThread(check.thread, thread, check.identity, now).toList ++
      PostRateLimit.checkBoard(check.boardSettings, board, check.identity, now)
    if (!check.enforce) Verdict.Store(rejections.map(PostRateFinding.Rejected(_)) ++ Option.when(copipe)(PostRateFinding.Copipe))
    else rejections.headOption.map(Verdict.Refuse(_)).getOrElse(if (copipe) Verdict.Swallow else Verdict.Store(Nil))
  }
}
