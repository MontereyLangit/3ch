package io._3ch.ch3.service.posting

import io._3ch.ch3.service.posting.PosterIdentityService.{Input, PublicIdentity, Source}
import io._3ch.ch3.util.WebHasher
import io._3ch.ch3.common.model.BbsSettings
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class PosterIdentityServiceSuite extends FunSuite {
  // 2023-11-16 07:13:20 JST（7日の区切りの初日）
  private val poster =
    Input("sample", "1700000000", 1700086400L, Some(Source.Account("account-1")), false, "2516", "JP", "Tokyo", "Mozilla/5.0", false, false)

  private def derive(settings: String, input: Input = poster): Future[PublicIdentity] = {
    val effective = BbsSettings.parse(settings, "\n")
    PosterIdentityService.derive(WebHasher, "salt", effective, effective, input)
  }

  test("BBS_IDCHANGE=checked なら、同じ人のIDだけをスレごとに変える") {
    val other = poster.copy(threadKey = "1700000001")
    for {
      plain <- derive("")
      same <- derive("", other)
      first <- derive("BBS_IDCHANGE=checked")
      again <- derive("BBS_IDCHANGE=checked")
      second <- derive("BBS_IDCHANGE=checked", other)
    } yield {
      assertEquals(same, plain)
      assertEquals(again, first)
      assertEquals(Set(plain, first, second).map(_.id.take(11)).size, 3)
      assertEquals(Set(plain, first, second).map(identity => (identity.id.drop(11), identity.slip)).size, 1)
    }
  }

  test("BBS_ID と BBS_SLIP は別々に表示を決める") {
    val b = "[A-Za-z0-9+/]"
    Future.traverse(Seq(
      ("", s"ID:$b{10}", s"ﾜｯﾁｮｲ $b{2}-[0-9a-f]{16}"),
      ("BBS_SLIP=none", s"ID:$b{8}", ""),
      ("BBS_SLIP=checked", s"ID:$b{9}", ""),
      ("BBS_SLIP=verbose", s"ID:$b{10}", ""),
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
      named <- Future.traverse(Seq("Twinkle/1.0", "ThreadMaster/1.0", "threadmaster"))(name =>
        derive("", poster.copy(registered = true, monazilla = true, userAgent = s"Monazilla/1.00 $name"))
      )
    } yield {
      assertEquals(Seq(registered, desktop, mobile).map(_.slip), Seq("ﾜｯﾁｮｲ", "ﾜｯﾁｮｲW", "ﾜｯﾁｮｲWW"))
      assertEquals(named.map(_.slip).distinct, Seq("ﾜｯﾁｮｲWW"), "OS名を送らない専ブラ")
    }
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

  test("年月は日本時間で区切る") {
    assertEquals(Seq(1701356399L, 1701356400L).map(PosterIdentityService.month), Seq("2023-11", "2023-12"))
  }

  test("作成者 ID はスレ立てだけに付け、登録ユーザーは ID、それ以外は識別子から作る9桁の数字にする") {
    val guest = poster.copy(creating = true)
    val member = guest.copy(registered = true)
    for {
      reply <- derive("")
      number <- derive("", guest)
      same <- derive("", guest.copy(source = Some(Source.Account("account-2"))))
      other <- derive("", guest.copy(userAgent = "Other"))
      id <- derive("", member)
      hidden <- Future.traverse(Seq("BBS_SLIP=none" -> guest, "BBS_SLIP=checked" -> guest, "BBS_ID=none" -> member))(derive(_, _))
    } yield {
      assertEquals(reply.creator, None)
      assert(number.creator.exists(_.matches("[0-9]{9}")), number.creator.toString)
      assertEquals((same.slip, same.creator), (number.slip, number.creator))
      assertNotEquals(other.creator, number.creator)
      assertEquals(id.creator, Some(id.id))
      assertEquals(hidden.map(_.creator), Seq(None, None, None))
    }
  }

  test("ID と識別子は BBS_ID の日数ごと、末尾は月ごとに変わり、板ごとにも変わる") {
    val day = 86400L
    for {
      now <- derive("")
      tomorrow <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day))
      hidden <- derive("BBS_ID=none")
      hiddenTomorrow <- derive("BBS_ID=none", poster.copy(epochSeconds = poster.epochSeconds + day))
      nextWeek <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day * 7))
      nextMonth <- derive("", poster.copy(epochSeconds = poster.epochSeconds + day * 20))
      other <- derive("", poster.copy(board = "other"))
      account <- derive("", poster.copy(source = Some(Source.Account("account-2"))))
      network <- derive("", poster.copy(asn = "9999", region = "Osaka", country = "US"))
    } yield {
      assertEquals(tomorrow.id, now.id)
      assertEquals(tomorrow.slip, now.slip)
      assertNotEquals(nextWeek.slip, now.slip)
      assertNotEquals(hiddenTomorrow.slip, hidden.slip)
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
