package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.PosterIdentityService.{Input, PublicIdentity, Source}
import io._3ch.bbs.util.WebHasher
import io._3ch.common.model.BbsSettings
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class PosterIdentityServiceSuite extends FunSuite {
  // 2023-11-16 07:13:20 JST（7日の区切りの初日）
  private val poster = Input("sample", 1700086400L, Some(Source.Account("account-1")), false, "2516", "JP", "Tokyo", "Mozilla/5.0", false)

  private def derive(settings: String, input: Input = poster): Future[PublicIdentity] = {
    val effective = BbsSettings.parse(settings, "\n")
    PosterIdentityService.derive(WebHasher, "salt", effective, effective, input)
  }

  test("BBS_ID と BBS_SLIP は別々に表示を決める") {
    val b = "[A-Za-z0-9+/]"
    Future.traverse(Seq(
      ("", s"ID:$b{10}", s"ﾜｯﾁｮｲ $b{2}-[0-9a-f]{16}"),
      ("BBS_SLIP=none", s"ID:$b{8}", ""),
      ("BBS_SLIP=checked", s"ID:$b{9}", ""),
      ("BBS_SLIP=verbose", s"ID:$b{10}", ""),
      ("BBS_SLIP=vvvv", s"ID:$b{10}", "ﾜｯﾁｮｲ AS2516 Tokyo"),
      ("BBS_SLIP=vvvvv", s"ID:$b{10}", s"ﾜｯﾁｮｲ $b{4}-$b{4}"),
      ("BBS_ID=none", s"$b{2}", s"ﾜｯﾁｮｲ $b{2}-[0-9a-f]{16}"),
      ("BBS_ID=0\nBBS_SLIP=none", "", ""),
      ("BBS_ASN_NICKNAMES=船見", s"ID:$b{10}", s"船見 $b{2}-[0-9a-f]{16}")
    )) { (settings, id, slip) =>
      derive(settings).map { shown =>
        assert(shown.id.matches(id), s"$settings: ${shown.id}")
        assert(shown.slip.matches(slip), s"$settings: ${shown.slip}")
      }
    }.map(_ => ())
  }

  test("登録ユーザーの vvv はニックネームだけにし、専ブラは W、スマートフォンの専ブラは WW を付ける") {
    for {
      registered <- derive("", poster.copy(registered = true))
      desktop <- derive("", poster.copy(registered = true, monazilla = true))
      mobile <- derive("", poster.copy(registered = true, monazilla = true, userAgent = "Monazilla/1.00 2chMate (Android 14)"))
    } yield assertEquals(Seq(registered, desktop, mobile).map(_.slip), Seq("ﾜｯﾁｮｲ", "ﾜｯﾁｮｲW", "ﾜｯﾁｮｲWW"))
  }

  test("ID はセッションごとに変わり、アカウントとは区別する") {
    def id(source: Option[Source]): Future[String] = derive("", poster.copy(source = source)).map(_.id)
    for {
      session <- id(Some(Source.Session("s1")))
      same <- id(Some(Source.Session("s1")))
      other <- id(Some(Source.Session("s2")))
      account <- id(Some(Source.Account("s1")))
    } yield {
      assertEquals(same, session)
      assertEquals(Set(session, other, account).size, 3)
    }
  }

  test("ID は日数ごと、末尾は月ごと、識別子は日ごとに変わり、板ごとにも変わる") {
    val day = 86400L
    for {
      now <- derive("")
      tomorrow <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day))
      nextWeek <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day * 7))
      nextMonth <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day * 20))
      other <- derive("", poster.copy(board = "other"))
      account <- derive("", poster.copy(source = Some(Source.Account("account-2"))))
      network <- derive("", poster.copy(asn = "9999", region = "Osaka", country = "US"))
    } yield {
      assertEquals(tomorrow.id, now.id)
      assertNotEquals(tomorrow.slip, now.slip)
      assertNotEquals(nextWeek.id.take(11), now.id.take(11))
      assertEquals(nextWeek.id.drop(11), now.id.drop(11))
      assertNotEquals(nextMonth.id.drop(11), now.id.drop(11))
      assertNotEquals(other.id.take(11), now.id.take(11))
      assertNotEquals(other.slip, now.slip)
      assertEquals((account.id.drop(11), account.slip), (now.id.drop(11), now.slip))
      assertNotEquals(account.id, now.id)
      assertEquals(network.id.take(11), now.id.take(11))
      assertNotEquals(network.id.drop(11), now.id.drop(11))
    }
  }
}
