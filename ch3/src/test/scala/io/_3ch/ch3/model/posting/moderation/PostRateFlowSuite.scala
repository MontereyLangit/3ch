package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.model.posting.moderation.PostRateFlow.Verdict
import io._3ch.ch3.model.posting.moderation.PostRateLimit.{BoardSettings, Entry, ThreadSettings}
import munit.FunSuite

class PostRateFlowSuite extends FunSuite {
  private val t0 = 2000000000.0
  private val keys = PostRateKey.defaults
  private val me = PostRateIdentity("ip-a", "shiki-a")

  private def check(level: PostRateLevel): PostRateCheck =
    PostRateCheck(level, BypassLevel.Default, me, BoardSettings(Smb48Settings(18, 10, 86400), 5, 0, keys), ThreadSettings(2, 3600, keys))
  private val enforce = check(PostRateLevel.Enforce(Some(1)))
  private val log = check(PostRateLevel.Log)
  private val crowded = Seq(Entry(t0 - 1, me), Entry(t0 - 2, me))

  private def history(thread: Seq[Entry], board: Seq[Entry], records: Seq[Double] = Nil): PostRateHistory =
    PostRateHistory(thread, board, board, records)

  test("規制モードはスレ・板・コピペの順に、最初にあてはまる扱いにする") {
    assertEquals(PostRateFlow.judge(enforce, history(crowded, crowded), true, t0), Verdict.Refuse(PostRateRejection.ThreadRentou))
    assertEquals(PostRateFlow.judge(enforce, history(Nil, crowded), true, t0), Verdict.Refuse(PostRateRejection.Samba24(4)))
    assertEquals(PostRateFlow.judge(enforce, history(Nil, Nil), true, t0), Verdict.Swallow)
    assertEquals(PostRateFlow.judge(enforce, history(Nil, Nil), false, t0), Verdict.Store(Nil))
  }

  test("投稿量は板単位の間隔より先に、全板の履歴と別リストから判定する") {
    val listed = Seq.fill(8)(t0)
    assertEquals(
      PostRateFlow.judge(enforce, history(Nil, crowded, listed), true, t0) match {
        case Verdict.Refuse(rejection) => rejection.code
        case other                     => other.toString
      },
      "post-rate:smb48:violation"
    )
    assertEquals(
      PostRateFlow.judge(enforce, PostRateHistory(Nil, Nil, Seq.fill(10)(Entry(t0, me)), Nil), true, t0),
      Verdict.Refuse(PostRateRejection.Caution(10))
    )
  }

  test("同じ本文の書き込みは、間隔より後、吸い込みより先に判定する") {
    val copied = PostRateHistory(Nil, Nil, Seq.fill(3)(Entry(t0, me)), Seq(t0), Some(t0 - 100))
    assertEquals(PostRateFlow.judge(enforce, copied, true, t0), Verdict.Refuse(PostRateRejection.Copied(3, 1, 10, 3500)))
    assertEquals(PostRateFlow.judge(enforce, copied.copy(board = crowded), true, t0), Verdict.Refuse(PostRateRejection.Samba24(4)))
    assertEquals(
      PostRateFlow.judge(log, copied, false, t0),
      Verdict.Store(Seq(PostRateFinding.Rejected(PostRateRejection.Copied(3, 1, 10, 3500))))
    )
  }

  test("試行モードは拒否も吸い込みもせず、スレ・板・コピペの順に記録する") {
    assertEquals(
      PostRateFlow.judge(log, history(crowded, crowded), true, t0),
      Verdict.Store(Seq(
        PostRateFinding.Rejected(PostRateRejection.ThreadRentou),
        PostRateFinding.Rejected(PostRateRejection.Samba24(4)),
        PostRateFinding.Copipe
      ))
    )
    assertEquals(PostRateFlow.judge(log, history(Nil, Nil), false, t0), Verdict.Store(Nil))
  }
}
