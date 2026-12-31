package io._3ch.bbs.model.posting.moderation

import munit.FunSuite

class Smb48Suite extends FunSuite {
  import Smb48.*

  test("初投稿と無効時には待たない") {
    assertEquals(remaining(None, 1000L, 10), None)
    assertEquals(remaining(Some(1000L), 1000L, 0), None)
  }

  test("待ち秒数を切り上げ、期限ちょうどで解除する") {
    assertEquals(remaining(Some(1000L), 999L, 10), Some(10))
    assertEquals(remaining(Some(1000L), 10999L, 10), Some(1))
    assertEquals(remaining(Some(1000L), 11000L, 10), None)
    assertEquals(remaining(Some(1000L), 11001L, 10), None)
  }

  test("板の投稿枠と全板の最終時刻の新しい方から計算し、Samba24は重ねない") {
    val config =
      PostRateLimit.BoardSettings(Smb48Settings(0, 0, 86400), 60, 0, PostRateKey.defaults, smb48 = 10, accountLastPosted = Some(1000L))
    val poster = PostRateIdentity(aid = "a")
    val slots = Seq(PostRateLimit.Entry(2.0, poster))
    assertEquals(PostRateLimit.checkBoard(config, Nil, poster, 10.999), Some(PostRateRejection.SmbWait(1)))
    assertEquals(PostRateLimit.checkBoard(config, slots, poster, 11.0), Some(PostRateRejection.SmbWait(1)))
    assertEquals(PostRateLimit.checkBoard(config, slots, poster, 12.0), None)
    assertEquals(PostRateLimit.checkBoard(config, slots, PostRateIdentity(aid = "b"), 11.0), None)
  }

  private val t0 = 2000000000.0
  private def who(name: String): PostRateIdentity = PostRateIdentity(s"ip-$name", s"shiki-$name")
  private def entry(name: String, at: Double = t0): PostRateLimit.Entry = PostRateLimit.Entry(at, who(name))
  private def judge(
      settings: Smb48Settings,
      history: Seq[PostRateLimit.Entry],
      records: Seq[Double] = Nil,
      keys: Set[PostRateKey] = PostRateKey.defaults
  ): Option[PostRateRejection] = check(settings, history, records, who("a"), keys, t0)

  test("通常規制は直近 timecount 件のうち本人が timeclose 件以上で拒否する") {
    val history = Seq(entry("a"), entry("b"), entry("a"), entry("c"))
    assertEquals(judge(Smb48Settings(4, 2, 86400), history), Some(PostRateRejection.Caution(2)))
    assertEquals(judge(Smb48Settings(4, 3, 86400), history), None)
    assertEquals(judge(Smb48Settings(2, 2, 86400), history), None, "件数の外は数えない")
  }

  test("通常規制は timecount_limit ちょうどまでを数え、件数が 0 なら無効") {
    val history = Seq(entry("a", t0 - 100), entry("a", t0 - 101))
    assertEquals(judge(Smb48Settings(18, 1, 100), history.drop(1)), None)
    assertEquals(judge(Smb48Settings(18, 1, 100), history.take(1)), Some(PostRateRejection.Caution(1)))
    assertEquals(judge(Smb48Settings(0, 1, 100), history, Seq(t0)), None)
    assertEquals(judge(Smb48Settings(18, 0, 100), history, Seq(t0)), None)
  }

  test("照合キーは選んだもののどれかが一致すれば本人とみなし、空の値は照合しない") {
    val sameIp = Seq(PostRateLimit.Entry(t0, PostRateIdentity("ip-a", "other")))
    val settings = Smb48Settings(18, 1, 86400)
    assertEquals(judge(settings, sameIp), Some(PostRateRejection.Caution(1)))
    assertEquals(judge(settings, sameIp, keys = Set(PostRateKey.Shiki)), None)
    assertEquals(judge(settings, Seq(PostRateLimit.Entry(t0, PostRateIdentity()))), None)
  }

  test("補助規制は本人の件数と別リストの件数を足して timeclose 件以上で拒否する") {
    val settings = Smb48Settings(30, 3, 86400)
    val history = Seq(entry("a", t0 - 10), entry("a", t0 - 20))
    def violation(records: Double*): Option[(Int, Int)] = judge(settings, history, records).collect {
      case PostRateRejection.Violation(count, listed, 3, 30, _) => (count, listed)
    }
    assertEquals(violation(), None)
    assertEquals(violation(t0 - 1), Some((2, 1)))
    assertEquals(violation(t0 - 30 * 3600), None, "timecount 時間ちょうどで消える")
    assertEquals(judge(settings, Nil, Seq.fill(3)(t0)).map(_.code), Some("post-rate:smb48:violation"), "別リストだけでも拒否する")
    assertEquals(judge(settings, entry("a") +: history, Seq(t0)), Some(PostRateRejection.Caution(3)), "通常規制を優先する")
  }

  test("解除の見込みは、超過分が期間の経過か後の書き込みで消えるまでの秒数") {
    val settings = Smb48Settings(4, 2, 1000)
    def wait(history: Seq[PostRateLimit.Entry], records: Double*): Option[Int] =
      judge(settings, history, records).collect { case PostRateRejection.Violation(_, _, _, _, seconds) => seconds }
    // 100秒に2件の間隔なら、本人の書き込みはあと3件（150秒）で4件の外に出る
    assertEquals(wait(Seq(entry("b"), entry("a", t0 - 100)), t0), Some(150))
    assertEquals(wait(Nil, t0, t0 - 60), Some(4 * 3600 - 60))
    assertEquals(wait(Nil, t0, t0 - 60, t0 - 120), Some(4 * 3600 - 60), "2件が消えるまで待つ")
  }
}
