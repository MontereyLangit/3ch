package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.model.entity.{RecentPoster, RegulationRecord}
import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}
import munit.FunSuite

class ThreadCreationLimitSuite extends FunSuite {
  import ThreadCreationRejection.*

  private val now = 1700000000000L
  private def title(text: String): ThreadTitle = ThreadTitle.create(text).toOption.get
  private def limit(lv: Int = 0, settings: (String, String)*): ThreadCreationLimit =
    ThreadCreationLimit(
      ThreadCreationSettings.parse(Map("BBS_THREAD_TATESUGI" -> "2/100") ++ settings).toOption.get,
      BypassLevel.Default,
      lv
    )
  private val me =
    RecentPoster(
      BoardId.create("sample").toOption.get,
      "n",
      Some(title("題名")),
      Some("a"),
      Some("ip"),
      Some(2516),
      Some("JP"),
      Some("Tokyo"),
      Some("dev"),
      now
    )
  private val other = me.copy(
    subject = Some(title("別")),
    accountId = Some("b"),
    ip = Some("x"),
    asn = Some(1),
    region = Some("Osaka"),
    devicesId = None,
    createdAt = now - 1000
  )
  private val empty = ThreadCreationHistory(duplicated = false, None, Vector.empty, Vector.empty, Vector.empty)
  private def check(history: ThreadCreationHistory, limit: ThreadCreationLimit = limit()): Option[ThreadCreationRejection] =
    limit.check(title("題名"), me, history)
  private def records(entries: RegulationRecord*): ThreadCreationHistory = empty.copy(records = entries.toVector)
  private def record(asn: Long, region: String, device: String = "x", at: Long = now - 1000): RegulationRecord =
    RegulationRecord(Some(asn), Some(region), Some(device), at)

  test("スレ立ての間隔と同名は、件数の設定によらず先に判定する") {
    val key = ThreadKey.create(now / 1000 - 10).toOption
    val history = empty.copy(duplicated = true, latestKey = key)
    val off = "BBS_THREAD_TATESUGI" -> "0"
    assertEquals(check(history, limit(0, off, "BBS_THREAD_INTERVAL" -> "11")), Some(Interval))
    assertEquals(check(history, limit(0, off, "BBS_THREAD_INTERVAL" -> "10")), Some(Title), "ちょうどで解除する")
    assertEquals(check(history, limit(0, off, "BBS_THREAD_COPIPE_INTERVAL" -> "0")), None)
  }

  test("処理中のスレ立ても、間隔・同名・投稿者・回線の判定に入れる") {
    def pending(creator: RecentPoster, settings: (String, String)*): Option[ThreadCreationRejection] =
      check(empty.copy(pending = Vector(creator)), limit(3, settings*))
    assertEquals(pending(other), None)
    assertEquals(pending(other, "BBS_THREAD_INTERVAL" -> "2"), Some(Interval))
    assertEquals(pending(other.copy(subject = Some(title("題名")))), Some(Title))
    assertEquals(pending(other.copy(accountId = Some("a"))), Some(Account))
    assertEquals(pending(other.copy(asn = Some(2516), region = Some("Tokyo"))), Some(Network))
  }

  test("同じアカウントとIPは、件数と期間の中だけで拒否する") {
    def creators(entries: RecentPoster*): Option[ThreadCreationRejection] = check(empty.copy(creators = entries.toVector))
    val mine = other.copy(accountId = Some("a"))
    assertEquals(creators(mine), Some(Account))
    assertEquals(creators(other.copy(ip = Some("ip"))), Some(Ip))
    assertEquals(creators(other, other, mine), None)
    assertEquals(creators(mine.copy(createdAt = now - 100000)), None, "期限ちょうどで解除する")
    val capped = mine.copy(name = "管理人 ★ </b>(★)<b>")
    assertEquals(creators(capped), None)
    assertEquals(creators(capped, capped, mine), Some(Account), "免除される投稿者は件数にも数えない")
  }

  test("Lv2以下はAS・県・端末のどれか、Lv3以上はASと県の組だけで拒否し、Lv10は判定しない") {
    val cases = Seq(
      record(2516, "Tokyo") -> Seq(Some(Network), Some(Network), None),
      record(2516, "Osaka") -> Seq(Some(Network), None, None),
      record(1, "Tokyo") -> Seq(Some(Network), None, None),
      record(1, "Osaka", "dev") -> Seq(Some(Device), None, None),
      record(1, "Osaka") -> Seq(None, None, None)
    )
    cases.foreach { (entry, expected) => assertEquals(Seq(2, 3, 10).map(lv => check(records(entry), limit(lv))), expected, entry.toString) }
  }

  test("回線は直近の件数と期間の中だけを照合する") {
    val far = record(1, "Osaka")
    assertEquals(check(records(far, record(2516, "Tokyo"))), Some(Network))
    assertEquals(check(records(far, far, record(2516, "Tokyo"))), None)
    assertEquals(check(records(record(2516, "Tokyo", at = now - 100000))), None)
    assertEquals(check(records(record(2516, "Tokyo")), limit(0, "BBS_THREAD_TATESUGI" -> "0")), None)
  }

  test("指定したASは県によらず、海外は国とASによらず1つのグループにする") {
    assertEquals(check(records(record(2516, "Osaka")), limit(3, "BBS_THREAD_JUNBAN_AS_ONLY" -> "AS2516")), Some(Network))
    val abroad = PosterGroup.of(other.copy(country = Some("US"), asn = Some(15169), region = Some("California")))
    val visitor = PosterGroup.of(me.copy(country = Some("GB"), asn = Some(123), region = Some("England")))
    assertEquals(visitor.matched(abroad.record(now), 3, Set.empty), Some(PosterGroupMatch.Network))
    assertEquals(visitor.matched(record(1, "Osaka"), 0, Set.empty), None)
  }

  test("国が不明な投稿者どうしは回線でまとめない") {
    val unknown = PosterGroup.of(me.copy(country = Some("XX"), devicesId = None))
    assertEquals(unknown, PosterGroup(None, None, None))
    assertEquals(unknown.matched(unknown.record(now), 0, Set.empty), None)
    assertEquals(PosterGroup.of(me.copy(country = None)).asn, None)
  }
}
