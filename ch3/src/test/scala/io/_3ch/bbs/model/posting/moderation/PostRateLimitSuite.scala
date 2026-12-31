package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.posting.PosterName
import io._3ch.bbs.model.posting.moderation.PostRateLimit.{BoardSettings, Entry, ThreadSettings}
import io._3ch.bbs.model.entity.{Post, PosterLog, RecentPoster}
import io._3ch.common.model.BbsSettings
import munit.FunSuite

class PostRateLimitSuite extends FunSuite {
  private val t0 = 2000000000.0
  private val keys = PostRateKey.defaults

  private def who(name: String): PostRateIdentity = PostRateIdentity(s"ip-$name", s"shiki-$name")
  private def entry(name: String, at: Double = t0): Entry = Entry(at, who(name))
  private def board(timecount: Int = 18, timeclose: Int = 10, samba24: Int = 0, fr: Int = 0, keys: Set[PostRateKey] = keys): BoardSettings =
    BoardSettings(timecount, timeclose, samba24, fr, keys)

  test("ごんたくれは直近 timecount 件のうち同一投稿者が timeclose 件以上で拒否する") {
    val history = Seq(entry("a"), entry("b"), entry("a"), entry("c"))
    assertEquals(PostRateLimit.checkBoard(board(4, 2), history, who("a"), t0), Some(PostRateRejection.Gontakure))
    assertEquals(PostRateLimit.checkBoard(board(4, 3), history, who("a"), t0), None)
    assertEquals(PostRateLimit.checkBoard(board(2, 2), history, who("a"), t0), None, "件数窓の外は数えない")
  }

  test("ごんたくれは 24 時間ちょうどまでを数え、0 で無効") {
    val history = Seq(entry("a", t0 - 86400), entry("a", t0 - 86401))
    assertEquals(PostRateLimit.checkBoard(board(18, 1), history.drop(1), who("a"), t0), None)
    assertEquals(PostRateLimit.checkBoard(board(18, 1), history.take(1), who("a"), t0), Some(PostRateRejection.Gontakure))
    assertEquals(PostRateLimit.checkBoard(board(0, 1), history, who("a"), t0), None)
    assertEquals(PostRateLimit.checkBoard(board(18, 0), history, who("a"), t0), None)
  }

  test("Samba24 は秒数以内の同一投稿者で拒否し、残り秒数を切り上げて返す") {
    val history = Seq(entry("a", t0 - 3.5), entry("a", t0 - 8))
    assertEquals(PostRateLimit.checkBoard(board(samba24 = 10), history, who("a"), t0), Some(PostRateRejection.Samba24(7)))
    assertEquals(
      PostRateLimit.checkBoard(board(samba24 = 10), Seq(entry("a", t0 - 10)), who("a"), t0),
      Some(PostRateRejection.Samba24(1)),
      "ちょうど境界も対象"
    )
    assertEquals(PostRateLimit.checkBoard(board(samba24 = 10), Seq(entry("a", t0 - 10.5)), who("a"), t0), None)
    assertEquals(PostRateLimit.checkBoard(board(samba24 = 0), history, who("a"), t0), None)
    assertEquals(PostRateLimit.checkBoard(board(samba24 = 10), history, who("b"), t0), None)
  }

  test("Samba24 は BBS_RENTOU_KEYS によらず IP か aid の一致だけで照合し、識別子だけの一致では拒否しない") {
    val identity = PostRateIdentity("ip", "shiki", "aid")
    def check(other: PostRateIdentity, keys: Set[PostRateKey] = keys): Option[PostRateRejection] =
      PostRateLimit.checkBoard(board(samba24 = 10, keys = keys), Seq(Entry(t0 - 2, other)), identity, t0)
    assertEquals(check(PostRateIdentity("other", "shiki", "")), None)
    assertEquals(check(PostRateIdentity("ip", "other", "")), Some(PostRateRejection.Samba24(8)))
    assertEquals(check(PostRateIdentity("other", "other", "aid")), Some(PostRateRejection.Samba24(8)))
    assertEquals(
      check(PostRateIdentity("ip", "other", ""), keys = Set(PostRateKey.Shiki)),
      Some(PostRateRejection.Samba24(8)),
      "照合キーの設定は見ない"
    )
    assertEquals(check(PostRateIdentity()), None)
    assertEquals(
      PostRateLimit.checkBoard(board(samba24 = 10), Seq(Entry(t0, PostRateIdentity())), PostRateIdentity(), t0),
      None,
      "空の値は照合しない"
    )
  }

  test("広域連投規制は秒数以内に識別子が一致すれば拒否し、残り秒数を切り上げて返す") {
    val identity = PostRateIdentity("ip", "shiki", "aid")
    def check(at: Double, other: PostRateIdentity = PostRateIdentity("other", "shiki", ""), fr: Int = 1): Option[PostRateRejection] =
      PostRateLimit.checkBoard(board(fr = fr), Seq(Entry(at, other)), identity, t0)
    assertEquals(check(t0), Some(PostRateRejection.Fr(1)))
    assertEquals(check(t0 - 1), Some(PostRateRejection.Fr(1)), "ちょうど境界も対象")
    assertEquals(check(t0 - 1.5), None)
    assertEquals(check(t0 - 3.5, fr = 10), Some(PostRateRejection.Fr(7)))
    assertEquals(check(t0, fr = 0), None, "0 で無効")
    assertEquals(check(t0, PostRateIdentity("ip", "other", "aid")), None, "識別子以外の一致は見ない")
  }

  test("checksFr が偽なら fr が有効でも広域連投規制を判定しない") {
    val history = Seq(Entry(t0, PostRateIdentity("other", "shiki-a")))
    val settings = board(fr = 10)
    assertEquals(PostRateLimit.checkBoard(settings, history, who("a"), t0), Some(PostRateRejection.Fr(10)))
    assertEquals(PostRateLimit.checkBoard(settings.copy(checksFr = false), history, who("a"), t0), None)
  }

  test("BBS_FR_LEVEL が 0 か空なら識別子が一致しても広域連投規制で拒否しない") {
    val history = Seq(Entry(t0, PostRateIdentity("other", "shiki-a")))
    def check(text: String): Option[PostRateRejection] = {
      val settings = BbsSettings.parse(text, "\n")
      val rate = PostRateSettings.from(settings, settings)
      PostRateLimit.checkBoard(PostRateCheck(rate.level, rate.pass, who("a"), rate.board, rate.thread).boardSettings, history, who("a"), t0)
    }
    assertEquals(check("BBS_FR_LEVEL=0\nBBS_FR_SECOND=10\n"), None)
    assertEquals(check("BBS_FR_LEVEL=\nBBS_FR_SECOND=10\n"), None)
    assertEquals(check("BBS_FR_SECOND=10\n"), Some(PostRateRejection.Fr(10)))
    assertEquals(check("BBS_FR_LEVEL=1\nBBS_FR_SECOND=10\n"), Some(PostRateRejection.Fr(10)))
    assertEquals(check("BBS_FR_LEVEL=log\nBBS_FR_SECOND=10\n"), Some(PostRateRejection.Fr(10)), "log は判定して記録する")
    assertEquals(check("BBS_FR_LEVEL=1\nBBS_FR_SECOND=0\n"), None, "BBS_FR_SECOND=0 も無効")
  }

  test("広域連投規制は識別子が空なら照合しない") {
    val history = Seq(Entry(t0, PostRateIdentity("other", "", "")))
    assertEquals(PostRateLimit.checkBoard(board(fr = 10), history, PostRateIdentity("ip", "", ""), t0), None)
    assertEquals(
      PostRateLimit.checkBoard(board(fr = 10), Seq(Entry(t0, PostRateIdentity("other", "shiki", ""))), PostRateIdentity("ip", "", ""), t0),
      None
    )
  }

  test("ごんたくれ、Samba24、広域連投規制の順に判定する") {
    assertEquals(PostRateLimit.checkBoard(board(18, 1, 10, 10), Seq(entry("a")), who("a"), t0), Some(PostRateRejection.Gontakure))
    assertEquals(PostRateLimit.checkBoard(board(18, 10, 10, 10), Seq(entry("a")), who("a"), t0), Some(PostRateRejection.Samba24(10)))
    val sameShiki = Seq(Entry(t0, PostRateIdentity("other", "shiki-a")))
    assertEquals(PostRateLimit.checkBoard(board(18, 10, 10, 10), sameShiki, who("a"), t0), Some(PostRateRejection.Fr(10)))
  }

  test("ごんたくれの照合キーは選んだもののどれかが一致すれば同一で、空の値は照合しない") {
    val sameIp = Seq(Entry(t0, PostRateIdentity("ip", "other")))
    val identity = PostRateIdentity("ip", "mine")
    assert(PostRateLimit.checkBoard(board(timeclose = 1), sameIp, identity, t0).isDefined)
    assertEquals(PostRateLimit.checkBoard(board(timeclose = 1, keys = Set(PostRateKey.Shiki)), sameIp, identity, t0), None)
    assertEquals(PostRateLimit.checkBoard(board(timeclose = 1), Seq(Entry(t0, PostRateIdentity())), PostRateIdentity(), t0), None)
    assert(PostRateLimit.checkBoard(
      board(timeclose = 1, keys = Set(PostRateKey.Account)),
      Seq(Entry(t0, PostRateIdentity(aid = "x"))),
      PostRateIdentity(aid = "x"),
      t0
    ).isDefined)
  }

  test("照合キーの設定は id と知らない値を無視し、何も残らなければ既定") {
    assertEquals(PostRateKey.parse("ip, aid"), Set(PostRateKey.Ip, PostRateKey.Account))
    assertEquals(PostRateKey.parse("id,shiki"), Set(PostRateKey.Shiki))
    assertEquals(PostRateKey.parse("id"), PostRateKey.defaults)
    assertEquals(PostRateKey.parse(""), PostRateKey.defaults)
  }

  test("スレ単位は RESET 秒以内の同一投稿者が件数以上で拒否し、0 で無効") {
    val settings = ThreadSettings(2, 3600, keys)
    val recent = Seq(entry("a"), entry("b"), entry("a", t0 - 3600), entry("a", t0 - 3601))
    assertEquals(PostRateLimit.checkThread(settings, recent, who("a"), t0), Some(PostRateRejection.ThreadRentou))
    assertEquals(PostRateLimit.checkThread(settings, recent.take(2), who("a"), t0), None)
    assertEquals(PostRateLimit.checkThread(settings.copy(count = 0), recent, who("a"), t0), None)
    assertEquals(PostRateLimit.checkThread(settings.copy(resetSeconds = 0), recent, who("a"), t0), None, "RESET 0 は同じ秒だけ")
  }

  private def post(resNo: Int, message: String): Post = Post(resNo, "n", "", "d", "", message, None, 0)

  test("コピペは最後の 2 レスの本文との完全一致を見る") {
    val posts = Seq(post(1, "1行目"), post(2, "二"), post(3, "三"))
    assert(PostRateLimit.copipe(posts, "三"))
    assert(PostRateLimit.copipe(posts, "二"))
    assert(!PostRateLimit.copipe(posts, "1行目"), "3 レス前は見ない")
    assert(!PostRateLimit.copipe(posts, "三 "), "空白も含めて比べる")
    assert(!PostRateLimit.copipe(Nil, "三"))
  }

  test("コピペの照合からあぼーんしたレスを除く") {
    val posts = Seq(post(1, "一"), post(2, "消す").aboned)
    assert(!PostRateLimit.copipe(posts, "あぼーん"))
    assert(PostRateLimit.copipe(posts, "一"))
    assert(PostRateLimit.copipe(Seq(post(1, "あぼーん")), "あぼーん"), "ほかの欄もあぼーんでなければ通常のレス")
  }

  test("拒否コード") {
    val all = Seq(PostRateRejection.Gontakure, PostRateRejection.Samba24(7), PostRateRejection.Fr(3), PostRateRejection.ThreadRentou)
    assertEquals(
      all.map(_.code),
      Seq("post-rate:board:gontakure", "post-rate:board:samba24:7", "post-rate:board:fr:3", "post-rate:thread:rentou")
    )
  }

  private val shown = "名前 </b>(ﾜｯﾁｮｲ aB-0123456789abcdef)<b> </b>(主)<b>"
  private val capped = "管理人 ★ </b>(★)<b>"

  test("板の履歴は名前欄の識別子と、IP・アカウントから作り、免除される投稿者を除く") {
    def poster(name: String, ip: Option[String]) =
      RecentPoster(name, None, Some("a"), ip, None, None, None, None, 2500)
    val posters = Seq(poster(shown, Some("ip")), poster(capped, None))
    assertEquals(
      PostRateLimit.boardHistory(posters, BypassLevel.Default),
      Seq(Entry(2.5, PostRateIdentity("ip", "aB-0123456789abcdef", "a")))
    )
    assertEquals(PostRateLimit.boardHistory(posters, BypassLevel.Admin).size, 2)
  }

  test("ニックネーム・AS番号・KOROKORO だけの識別子は照合値にしない") {
    Seq("ﾜｯﾁｮｲW", "ﾜｯﾁｮｲ AS2516 Tokyo", "ﾜｯﾁｮｲ aBcD-eFgH", "★").foreach { slip =>
      assertEquals(PosterName.comparable(s"名前 </b>($slip)<b>"), "", slip)
    }
  }

  test("スレの履歴はレスに投稿者情報を番号で合わせ、無ければ識別子だけにする") {
    val posts = Seq(post(1, "a").copy(name = shown, createdAt = 1000), post(2, "b").copy(name = shown, createdAt = 2000))
    val log = PosterLog(2, Some("a"), None, None, Some("ip"), None, None, None, None, None, None, None, None, 2000, 9000)
    assertEquals(
      PostRateLimit.threadHistory(posts, Seq(log), BypassLevel.Default),
      Seq(Entry(1, PostRateIdentity("", "aB-0123456789abcdef", "")), Entry(2, PostRateIdentity("ip", "aB-0123456789abcdef", "a")))
    )
  }
}
