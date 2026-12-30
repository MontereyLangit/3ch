package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.RecentPoster
import io._3ch.bbs.model.posting.ClientIdentity
import io._3ch.bbs.model.posting.moderation.ThreadCreationRateLimit.Reason
import io._3ch.common.model.ThreadTitle
import munit.FunSuite

class ThreadCreationLimitSuite extends FunSuite {
  private val now = 1700000000.0
  private val group = ThreadCreationNetwork.group(Some("JP"), Some("2516"), Some("Tokyo"), Set.empty)
  private val limit = ThreadCreationLimit(
    ThreadCreationSettings.parse(Map("BBS_THREAD_TATESUGI" -> "2/100", "BBS_THREAD_JUNBAN" -> "2/200")).toOption.get,
    BypassLevel.Default,
    ClientIdentity("ip", "ua", group),
    "題名"
  )
  private val other =
    RecentPoster("n", ThreadTitle.create("別").toOption, None, Some("x"), Some(1), Some("JP"), Some("Osaka"), Some("y"), 1699999999000L)

  test("IP とスレタイは Narrow、UA とネットワークグループは Broad で拒否する") {
    def check(creator: RecentPoster): Option[ThreadCreationRejection] = limit.check(Seq(creator), now)
    assertEquals(check(other), None)
    assertEquals(check(other.copy(ip = Some("ip"))), Some(ThreadCreationRejection.Narrow(Reason.Ip)))
    assertEquals(check(other.copy(subject = ThreadTitle.create("題名").toOption)), Some(ThreadCreationRejection.Narrow(Reason.Title)))
    assertEquals(check(other.copy(userAgent = Some("ua"))), Some(ThreadCreationRejection.Broad(Reason.UserAgent)))
    assertEquals(
      check(other.copy(asn = Some(2516), region = Some("Tokyo"))),
      Some(ThreadCreationRejection.Broad(Reason.NetworkGroup))
    )
  }

  test("免除される投稿者のスレ立ては件数にも数えない") {
    val capped = other.copy(name = "管理人 ★ </b>(★)<b>", ip = Some("ip"))
    val mine = other.copy(ip = Some("ip"))
    assertEquals(limit.check(Seq(capped), now), None)
    assertEquals(limit.check(Seq(capped, capped, mine), now), Some(ThreadCreationRejection.Narrow(Reason.Ip)))
    assertEquals(limit.copy(pass = BypassLevel.Admin).check(Seq(capped), now), Some(ThreadCreationRejection.Narrow(Reason.Ip)))
  }

  test("履歴を読む期間は通常と広域の長い方") {
    assertEquals(limit.windowSeconds, 200d)
  }

  test("PHOEBEでは同じアカウントと回線を照合し、UAだけでは規制しない") {
    val current = limit.copy(account = Some("a"))
    val mine = other.copy(accountId = Some("a"))
    assertEquals(current.check(Seq(mine), now), Some(ThreadCreationRejection.Account))
    assertEquals(current.check(Seq(other.copy(userAgent = Some("ua"))), now), None)
    assertEquals(
      current.check(Seq(other.copy(asn = Some(2516), region = Some("Tokyo"))), now),
      Some(ThreadCreationRejection.Broad(Reason.NetworkGroup))
    )
    assertEquals(current.check(Seq(other, other, mine), now), None)
    assertEquals(current.check(Seq(mine), now + 98.999), Some(ThreadCreationRejection.Account))
    assertEquals(current.check(Seq(mine), now + 99), None)
    assertEquals(current.check(Seq(mine), now + 99.001), None)
    val slow = current.copy(interval = 2)
    assertEquals(slow.check(Seq(other), now + 0.999), Some(ThreadCreationRejection.Interval))
    assertEquals(slow.check(Seq(other), now + 1), None)
    assertEquals(slow.check(Seq(other), now + 1.001), None)
  }
}
