package io._3ch.bbs.durable.codec

import io._3ch.bbs.domain.posting.{ClientIdentity, ThreadOwner, ThreadPosting}
import io._3ch.bbs.domain.posting.moderation.{
  PostRateCheck, PostRateHistory, PostRateIdentity, PostRateKey, PostRateLevel, PostRateLimit, PostRateRecord, PostRateStatus,
  ThreadCreationLimit, ThreadCreationRateLimit, ThreadCreationRequest, ThreadRecentPosts
}
import io._3ch.common.domain.posting.{PhoebeAdmission, SageInput}
import io._3ch.common.domain.posting.command.{ChangeRule, ThreadSettingChange, ThreadSettingKey, ThreadSettingValue}
import munit.FunSuite
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

class PostingCodecSuite extends FunSuite {
  private val limit =
    ThreadCreationLimit(ThreadCreationRateLimit.Settings(2, 3600, 1, 60), ThreadCreationRequest(ClientIdentity("ip", "ua", "net"), "title"))
  private val owner = ThreadOwner("iph", "JP.x", "")
  private val sage = SageInput(mailSage = true, unixtime = "1700000100", roll = 0.25, boardForceSage = Some("600"), boardLive = None)
  private val create = ThreadPosting(
    Some("sample"),
    Some("1700000000"),
    Some("スレタイ"),
    sage = None,
    Some(700),
    create = true,
    Some("BBS_TITLE=板<>"),
    Some(limit),
    Some(owner)
  )

  test("encode した値を decode すると元に戻る") {
    assertEquals(PostingCodec.decode(PostingCodec.encode(create)), Some(create))
    val reply = ThreadPosting(Some("sample"), Some("1700000000"), Some("スレタイ"), Some(sage), Some(50d))
    assertEquals(PostingCodec.decode(PostingCodec.encode(reply)), Some(reply))
  }

  test("RPC の外形は従来のプレーンオブジェクト") {
    val encoded = PostingCodec.encode(create)
    assertEquals(
      js.Object.keys(encoded.asInstanceOf[js.Object]).toList,
      List(
        "bbs",
        "key",
        "title",
        "sageInput",
        "maxThreads",
        "create",
        "initialSettings",
        "creationLimit",
        "owner",
        "rateLimit",
        "commands",
        "phoebeAdmission"
      )
    )
    assertEquals(
      js.JSON.stringify(encoded.creationLimit),
      """{"ip":"ip","userAgent":"ua","networkGroup":"net","title":"title","tatesugi":2,"tatesugiResetSeconds":3600,"junban":1,"junbanResetSeconds":60}"""
    )
    assertEquals(js.JSON.stringify(encoded.owner), """{"ip":"iph","shikibetsu":"JP.x","account":""}""")
    val reply = PostingCodec.encode(ThreadPosting(Some("sample"), Some("1"), None))
    assert(js.isUndefined(reply.initialSettings) && js.isUndefined(reply.creationLimit) && js.isUndefined(reply.owner) &&
      js.isUndefined(reply.title))
  }

  test("連投規制の材料は値が真のときだけ読み、往復する") {
    val keys = Set(PostRateKey.Ip, PostRateKey.Account)
    val check = PostRateCheck(
      PostRateLevel.Enforce(Some(3)),
      PostRateIdentity("ip", "shiki", ""),
      PostRateLimit.BoardSettings(18, 10, 10, 1, keys),
      PostRateLimit.ThreadSettings(40, 3600, keys)
    )
    val reply = ThreadPosting(Some("sample"), Some("1"), None, rateLimit = Some(check))
    assertEquals(PostingCodec.decode(PostingCodec.encode(reply)), Some(reply))
    assertEquals(
      js.JSON.stringify(PostingCodec.encode(reply).rateLimit),
      """{"level":"3","ip":"ip","shiki":"shiki","aid":"","timecount":18,"timeclose":10,"samba24":10,"fr":1,"threadRentou":40,"threadRentouReset":3600,"keys":"ip,aid"}"""
    )
    assertEquals(PostingCodec.decode(js.Dynamic.literal(rateLimit = null)), Some(ThreadPosting()))
  }

  test("連投規制の材料に fr が無い旧形式は既定の秒数で読む") {
    val legacy = js.JSON.parse(
      """{"level":"","ip":"ip","shiki":"shiki","aid":"","timecount":18,"timeclose":10,"samba24":10,"threadRentou":40,"threadRentouReset":3600,"keys":"ip"}"""
    )
    assertEquals(PostRateCodec.decodeCheck(legacy).board.fr, 1)
    assertEquals(PostRateCodec.decodeCheck(legacy).level, PostRateLevel.Enforce(Some(1)), "level が空の旧形式は既定")
    val (board, enforce) =
      PostRateCodec.decodeBoardSettings(js.Dynamic.literal(timecount = 18, timeclose = 10, samba24 = 10, keys = "ip", enforce = true))
    assertEquals((board.fr, board.samba24, enforce), (1, 10, true))
    assertEquals(
      PostRateCodec.decodeBoardSettings(PostRateCodec.encodeBoardSettings(board.copy(fr = 0), enforce = false)),
      (board.copy(fr = 0), false)
    )
  }

  test("広域連投規制を判定しない段階は level を 0 で渡して往復する") {
    val keys = PostRateKey.defaults
    val check = PostRateCheck(
      PostRateLevel.Enforce(None),
      PostRateIdentity("ip", "shiki", ""),
      PostRateLimit.BoardSettings(18, 10, 10, 5, keys),
      PostRateLimit.ThreadSettings(40, 3600, keys)
    )
    val encoded = PostRateCodec.encodeCheck(check)
    assertEquals(encoded.level.asInstanceOf[String], "0")
    assertEquals(PostRateCodec.decodeCheck(encoded), check)
    assertEquals(
      PostRateCodec.decodeBoardSettings(PostRateCodec.encodeBoardSettings(check.boardSettings, check.enforce)),
      (check.board.copy(checksFr = false), true)
    )
  }

  test("スレの直近の投稿は短縮して保存し、全長の値で保存した旧形式も短縮して読む") {
    val full = "a" * 64
    val recent = ThreadRecentPosts(Vector(PostRateLimit.Entry(2e9, PostRateIdentity(full, full, ""))))
    val encoded = PostRateCodec.encodeRecent(recent)
    assertEquals(js.JSON.stringify(encoded), """[{"t":2000000000,"ip":"aaaaaaaaaaaa","shiki":"aaaaaaaaaaaa"}]""")
    val legacy = js.JSON.parse(s"""[{"t":2000000000,"ip":"$full","shiki":"$full","aid":""}]""").asInstanceOf[js.Any]
    assertEquals(PostRateCodec.decodeRecent(legacy), PostRateCodec.decodeRecent(encoded))
  }

  test("スレの直近の投稿は上限の件数でも DO の値の上限 128 KiB に十分収まる") {
    val full = "f" * 64
    val identity = PostRateIdentity(full, full, full)
    val settings = PostRateLimit.ThreadSettings(40, 315360000, PostRateKey.defaults)
    val recent = (1 to ThreadRecentPosts.MaxPosts + 10).foldLeft(ThreadRecentPosts.empty)((acc, n) =>
      acc.appended(PostRateLimit.Entry(1999999999.123 + n, identity), settings, 2e9)
    )
    assertEquals(recent.posts.size, ThreadRecentPosts.MaxPosts)
    assert(js.JSON.stringify(PostRateCodec.encodeRecent(recent)).length < 100 * 1000)
  }

  test("板の連投履歴の 1 ページは全長のハッシュでも DO の値の上限 128 KiB に十分収まる") {
    val full = "f" * 64
    val records = (1 to PostRateHistory.PageSize).map { n =>
      PostRateRecord(s"${"9" * 10}:${"u" * 36}", 1999999999.123 + n, PostRateIdentity(full, full, full), PostRateStatus.Completed)
    }
    assert(js.JSON.stringify(records.map(PostRateCodec.encodeRecord).toJSArray).length < 64 * 1024)
  }

  test("スレ設定の変更は往復する") {
    val changes = List(
      ThreadSettingChange(ThreadSettingKey.Phoebe, ThreadSettingValue.Level(5), ChangeRule.Assign, Some("2")),
      ThreadSettingChange(ThreadSettingKey.Live, ThreadSettingValue.Flag(false), ChangeRule.Raise, None),
      ThreadSettingChange(ThreadSettingKey.ForceSage, ThreadSettingValue.Seconds(9999999999L), ChangeRule.Lower, Some(""))
    )
    val reply = ThreadPosting(Some("sample"), Some("1"), None, settingChanges = changes)
    assertEquals(PostingCodec.decode(PostingCodec.encode(reply)), Some(reply))
    assertEquals(
      js.JSON.stringify(PostingCodec.encode(reply.copy(settingChanges = changes.take(1))).commands),
      """{"settings":[{"key":"BBS_PHOEBE","value":"5","rule":"assign","board":"2"}]}"""
    )
    assert(js.isUndefined(PostingCodec.encode(ThreadPosting()).commands))
  }

  test("スレ設定の変更が 1 項目でも不正なら全体を例外にする") {
    val good = js.Dynamic.literal(key = "BBS_PHOEBE", value = "3", rule = "raise", board = "0")
    def item(key: js.Any = "BBS_PHOEBE", value: js.Any = "3", rule: js.Any = "raise", board: js.Any = js.undefined): js.Dynamic =
      js.Dynamic.literal(key = key, value = value, rule = rule, board = board)
    val invalid = Seq[(String, js.Any)](
      "配列でない" -> "x",
      "無い" -> js.undefined,
      "空" -> js.Array[js.Any](),
      "11 件" -> js.Array[js.Any](Seq.fill(11)(good)*),
      "キーの重複" -> js.Array[js.Any](good, item(value = "4")),
      "null の項目" -> js.Array[js.Any](null),
      "知らないキー" -> js.Array[js.Any](good, item(key = "BBS_SLIP")),
      "文法に合わない値" -> js.Array[js.Any](item(value = "11")),
      "数値の値" -> js.Array[js.Any](item(value = 3)),
      "知らない向き" -> js.Array[js.Any](item(rule = "clear")),
      "キーに無い向き" -> js.Array[js.Any](item(rule = "lower")),
      "staff の規則を持たないキーの assign" -> js.Array[js.Any](item(key = "BBS_LIVE", value = "checked", rule = "assign")),
      "数値の板の値" -> js.Array[js.Any](item(board = 1))
    )
    invalid.foreach { case (label, settings) =>
      val error =
        intercept[js.JavaScriptException](PostingCodec.decode(js.Dynamic.literal(commands = js.Dynamic.literal(settings = settings))))
      assert(error.getMessage.contains("commands"), label)
    }
  }

  test("sage の判定に使う値は、無ければ読まず、形が不正なら例外にする") {
    val valid = PostingCodec.encode(ThreadPosting(sage = Some(sage))).sageInput
    assertEquals(js.JSON.stringify(valid), """{"mail":true,"unixtime":"1700000100","roll":0.25,"boardForceSage":"600"}""")
    def broken(change: js.Dynamic => Unit): js.Dynamic = {
      val copy = js.JSON.parse(js.JSON.stringify(valid))
      change(copy)
      js.Dynamic.literal(sageInput = copy)
    }
    Seq(
      js.Dynamic.literal(sageInput = true),
      broken(_.mail = 1),
      broken(_.unixtime = 1700000100),
      broken(_.roll = 1),
      broken(_.roll = "0.5"),
      broken(_.boardLive = 1)
    ).foreach(value => intercept[js.JavaScriptException](PostingCodec.decode(value)))
  }

  test("書き込み直前の Lv の判定条件は往復し、0〜10 の整数でない値は判定し直さない") {
    val reply = ThreadPosting(Some("sample"), Some("1"), None, admission = Some(PhoebeAdmission(2, exempt = true, 1)))
    assertEquals(PostingCodec.decode(PostingCodec.encode(reply)), Some(reply))
    assertEquals(js.JSON.stringify(PostingCodec.encode(reply).phoebeAdmission), """{"lv":2,"exempt":true,"board":1}""")
    assertEquals(PostingCodec.decode(PostingCodec.encode(ThreadPosting(Some("sample"), Some("1"), None))).flatMap(_.admission), None)
    Seq(
      js.Dynamic.literal(lv = 11, exempt = false, board = 0),
      js.Dynamic.literal(lv = "3", exempt = false, board = 0),
      js.Dynamic.literal(lv = 3, exempt = false),
      js.Dynamic.literal(lv = 3, exempt = false, board = -1)
    )
      .foreach(value => assertEquals(PostingCodec.decode(js.Dynamic.literal(phoebeAdmission = value)), Some(ThreadPosting())))
  }

  test("null と undefined は投稿情報なし") {
    assertEquals(PostingCodec.decode(js.undefined), None)
    assertEquals(PostingCodec.decode(null.asInstanceOf[js.Dynamic]), None)
  }

  test("旧形式: 欠けた項目と真偽値の sage は None、真偽は JavaScript の真偽判定で読む") {
    assertEquals(PostingCodec.decode(js.Dynamic.literal()), Some(ThreadPosting()))
    val legacy =
      js.Dynamic.literal(bbs = "board1", key = 1700000000, title = null, resNum = 1, sage = true, maxThreads = "500", create = "yes")
    assertEquals(
      PostingCodec.decode(legacy),
      Some(ThreadPosting(Some("board1"), Some("1700000000"), None, maxThreads = Some(500), create = true))
    )
    val falsy = js.Dynamic.literal(sage = 0, create = "", maxThreads = null)
    assertEquals(PostingCodec.decode(falsy), Some(ThreadPosting()))
  }

  test("初期スレ設定・スレ立て規制・スレ主は create が真で値が真のときだけ読む") {
    val reply = PostingCodec.encode(create)
    reply.create = false
    assertEquals(PostingCodec.decode(reply), Some(create.copy(create = false, initialSettings = None, creationLimit = None, owner = None)))
    val empty = js.Dynamic.literal(create = true, initialSettings = "", creationLimit = null, owner = 0)
    assertEquals(PostingCodec.decode(empty), Some(ThreadPosting(create = true)))
  }
}
