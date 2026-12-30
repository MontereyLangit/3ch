package io._3ch.common.domain.identity

import io._3ch.common.domain.{BbsSettings, BoardId}
import munit.FunSuite

class PublicIdentifierSuite extends FunSuite {
  private val jis: Int => Boolean = c => c >= 0x3041 && c <= 0x9fff
  private val board = BoardId.create("test").toOption.get

  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  private def resolve(text: String): Option[IdentifierPolicy] = IdentifierPolicy.resolve(settings(text), jis)

  private def check(previous: String, next: String): Either[IdentifierSettingError, Unit] =
    IdentifierSettingsCheck.checkBoard(settings(previous), settings(next), jis)

  test("公開済みの方式だけを読み、末尾の桁数は off 0・checked 1・ほか 2") {
    assertEquals(SlipMode.values.map(_.suffixLength).toSeq, Seq(0, 1, 2, 2))
    Seq("off", "checked", "vvv", "vvvvv").foreach(v => assertEquals(SlipMode.parse(v).map(_.value), Some(v)))
    Seq("", "1", "2", "vvvv", "vvvvvv", "VVV").foreach(v => assertEquals(SlipMode.parse(v), None))
  }

  test("BBS_SLIP が無いか使えない値の板は従来の方式") {
    Seq("", "BBS_ID=on", "BBS_SLIP=", "BBS_SLIP=1", "BBS_SLIP=2", "BBS_SLIP=vvvv", "BBS_SLIP=x")
      .foreach(text => assertEquals(resolve(text), None, text))
  }

  test("実効設定はキーと値の空白を除き、BBS_ID の既定は off、周期は範囲に丸める") {
    assertEquals(resolve("BBS_SLIP = vvv"), Some(IdentifierPolicy(SlipMode.Vvv, false, 86400, None)))
    assert(resolve("BBS_SLIP=vvv\nBBS_ID = on").exists(_.idVisible))
    assertEquals(resolve("BBS_SLIP=vvv\nBBS_ID_RESET=1").map(_.resetSeconds), Some(86400L))
    assertEquals(resolve("BBS_SLIP=vvv\nBBS_ID_RESET=604800").map(_.resetSeconds), Some(604800L))
    assertEquals(resolve("BBS_SLIP=vvv\nBBS_ID_RESET=9999999").map(_.resetSeconds), Some(2678400L))
    assertEquals(resolve("BBS_SLIP=vvv\nBBS_ID_RESET=abc").map(_.resetSeconds), Some(86400L))
    assertEquals(resolve("BBS_SLIP=vvv\nBBS_ASN_NICKNAMES=a<b").flatMap(_.nicknames), None)
    assertEquals(
      resolve("BBS_SLIP=vvv\nBBS_ASN_NICKNAMES= 船見 ,,なもり,船見").flatMap(_.nicknames).map(_.entries),
      Some(Vector("船見", "なもり"))
    )
  }

  test("ニックネームの一覧は件数・文字数・文字を検証する") {
    def parse(raw: String) = AsnNicknamePool.parse(raw, jis).map(_.map(_.entries.size))
    assertEquals(parse(""), Right(None))
    assertEquals(parse(" , ,"), Right(None))
    assertEquals(parse((1 to 256).mkString(",")), Right(Some(256)))
    assertEquals(parse((1 to 257).mkString(",")), Left(NicknamePoolError.TooMany(257)))
    assertEquals(parse("あ" * 16), Right(Some(1)))
    assertEquals(parse("あ" * 17), Left(NicknamePoolError.TooLong("あ" * 17)))
    Seq("a<b", "a&b", "a=b", "a b", "a\u0001b", "★", "◆", "①😀").foreach { entry =>
      assertEquals(parse(entry), Left(NicknamePoolError.UnsafeCharacter(entry)))
    }
  }

  test("管理画面の検証は書き換えた識別子の設定だけを調べる") {
    assertEquals(check("BBS_SLIP=1", "BBS_SLIP=1"), Right(()))
    assertEquals(check("", "BBS_SLIP=1"), Left(IdentifierSettingError.RetiredSlip("1")))
    assertEquals(check("", "BBS_SLIP=vvvv"), Left(IdentifierSettingError.UnreleasedSlip("vvvv")))
    assertEquals(check("", "BBS_SLIP=vv"), Left(IdentifierSettingError.UnknownSlip("vv")))
    assertEquals(check("BBS_ID = x", "BBS_ID = x"), Right(()))
    assertEquals(check("", "BBS_ID=x"), Left(IdentifierSettingError.InvalidId("x")))
    assertEquals(check("", "BBS_ASN_NICKNAMES=a<"), Left(IdentifierSettingError.InvalidNicknames(NicknamePoolError.UnsafeCharacter("a<"))))
  }

  test("BBS_ID_RESET は BBS_SLIP の板だけで調べ、初めて指定するときは保存済みの値も調べる") {
    assertEquals(check("BBS_ID_RESET=86400", "BBS_ID_RESET=1"), Right(()))
    assertEquals(check("BBS_SLIP=1", "BBS_SLIP=1\nBBS_ID_RESET=3600"), Right(()))
    assertEquals(check("BBS_SLIP=1\nBBS_ID_RESET=1", "BBS_SLIP=vvv\nBBS_ID_RESET=1"), Left(IdentifierSettingError.InvalidReset("1")))
    assertEquals(check("BBS_ID_RESET=1", "BBS_ID_RESET=1\nBBS_SLIP=vvv"), Left(IdentifierSettingError.InvalidReset("1")))
    assertEquals(check("BBS_SLIP=vvv\nBBS_ID_RESET=1", "BBS_SLIP=vvv\nBBS_ID_RESET=1"), Right(()))
    assertEquals(check("BBS_SLIP=vvv", "BBS_SLIP=vvv\nBBS_ID_RESET=2678401"), Left(IdentifierSettingError.InvalidReset("2678401")))
    assertEquals(check("BBS_SLIP=vvv", "BBS_SLIP=vvv\nBBS_ID_RESET=2678400"), Right(()))
  }

  test("暦月と暦日は日本時間の 0 時で切り替わる") {
    // 順に JST の 2027-01-31 23:59:59、2027-02-01、2028-02-29 12:00、2028-03-01、2026-12-31 23:59:59、1970-01-01
    def month(unixtime: Long) = IdentifierPeriod.monthOf(unixtime).index
    assertEquals(month(1801407599L), 2027L * 12)
    assertEquals(month(1801407600L), 2027L * 12 + 1)
    assertEquals(month(1835406000L), 2028L * 12 + 1)
    assertEquals(month(1835449200L), 2028L * 12 + 2)
    assertEquals(month(1798729199L), 2026L * 12 + 11)
    assertEquals(month(-32400L), 1970L * 12)
    val midnight = 1801407600L // 2027-02-01 00:00:00 JST
    assertEquals(IdentifierPeriod.dayOf(midnight).index, IdentifierPeriod.dayOf(midnight - 1).index + 1)
    assertEquals(IdentifierPeriod.dayOf(midnight).index.toDouble, DateSalt.window(midnight.toString, "86400"))
    assertEquals(IdentifierPeriod.resetOf(midnight, 86400).index, IdentifierPeriod.dayOf(midnight).index)
  }

  test("派生のメッセージは属性・板・期間・値の長さを含む") {
    val period = IdentifierPeriod.resetOf(1700000000L, 604800)
    assertEquals(
      IdentifierDerivation.message("core", board, period, "あい"),
      s"3ch-slip/2|core|test|r604800:${period.index}|2:あい"
    )
    assertEquals(IdentifierDerivation.message("suffix-a", board, IdentifierPeriod.Month(5), "1"), "3ch-slip/2|suffix-a|test|m:5|1:1")
  }

  test("ハッシュは 4 桁で 1 文字にする") {
    assertEquals(IdentifierDerivation.index("ffffffffffff0000"), 0xffffffffffffL)
    assertEquals(IdentifierDerivation.base62("0000003d003e", 3), "0z0")
    assertEquals(IdentifierDerivation.base64("0000003f0040", 3), "A/A")
  }

  test("16 桁スリップと ID 欄の形") {
    assertEquals(PublicIdentifierFormat.sixteen("H5", Seq("abc", "def", "000", "ghi", "jkl"), 12), "H5-abcdef000ghijkl*")
    assertEquals(PublicIdentifierFormat.id(Some("abcdefgh"), "AR"), "ID:abcdefghAR")
    assertEquals(PublicIdentifierFormat.id(None, "AR"), "ID:???AR")
    assertEquals(PublicIdentifierFormat.marker(true), "W")
    assertEquals(PublicIdentifierFormat.marker(false), "")
  }

  test("派生する部品が無い場合だけ鍵なしで決まる") {
    val off = IdentifierPolicy(SlipMode.Off, false, 86400, None)
    val account = PosterIdentity.Account("aid")
    assertEquals(PublicIdentifier.keyless(off, account), Some(PublicIdentifier("", None)))
    assertEquals(PublicIdentifier.keyless(off.copy(idVisible = true), PosterIdentity.Anonymous), Some(PublicIdentifier("", Some("ID:???"))))
    assertEquals(PublicIdentifier.keyless(off.copy(idVisible = true), account), None)
    assertEquals(PublicIdentifier.keyless(off.copy(mode = SlipMode.Checked), PosterIdentity.Anonymous), None)
  }
}
