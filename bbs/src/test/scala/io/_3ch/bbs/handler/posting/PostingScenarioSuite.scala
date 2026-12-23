package io._3ch.bbs.handler.posting

import munit.FunSuite
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
 * HTTP 入力からの通しの投稿を、外部契約以外の結果（dat の欄、sage と板の一覧の順、headline など）の明示アサーションで確かめる。
 * 応答全体と保存表現の全文は比べない（docs/posting-regression-tests.md）
 */
class PostingScenarioSuite extends FunSuite {
  import PostingScenarioKit.*

  private val CreateThread = s"sample/$NowKey"
  private val ExistingThread = s"sample/$ExistingKey"
  private val PostedAt = "2023/11/15(水) 07:13:20"

  /** スレ立てが sample/NowKey に保存され、板の一覧と headline が更新されたこと */
  private val CreatedHeadline = Some("1700000000\nsample<>sample＠3ch掲示板<>1700000000<>1700000000<>テスト本文\n")

  /** 既存スレへの返信が bump したときの板の一覧と headline */
  private val BumpedSubjects = Vector("1699990000.dat<>既存スレ (2)", "1699980000.dat<>別スレ (5)")
  private val NotBumpedSubjects = Vector("1699980000.dat<>別スレ (5)", "1699990000.dat<>既存スレ (2)")
  private val ReplyHeadline = Some("1700000000\nsample<>sample＠3ch掲示板<>1700000000<>1699990000<>返信本文\n")

  /** 完了応答で、書き込み先でないスレッドの dat が変わらないこと */
  private def completed(observation: Observation, key: String, resNum: Int, charset: String)(using munit.Location): Unit = {
    val response = observation.response.fold(e => fail(s"例外で終わった: $e"), identity)
    assertEquals(response.status, 200)
    assertEquals(outcome(response), PostingOutcome.CompletionResponse(key, resNum))
    assertEquals(response.header("content-type"), Some(s"text/html;charset=$charset"))
    assertContentLength(response)
    assertDat(observation, if key == NowKey then ExistingThread else CreateThread, DatExpectation.Appended(0))
  }

  /** 追記された最後の dat 行の欄。名前欄の識別子は比べず、前後の固定部分だけを見る */
  private def lastFields(observation: Observation, thread: String)(using munit.Location): Vector[String] = {
    val fields = datFields(observation.threads(thread).datLines.last)
    assertEquals(fields.length, 5, "dat 行の欄の数")
    fields
  }

  private def assertName(name: String, prefix: String, suffix: String)(using munit.Location): Unit = {
    assert(name.startsWith(prefix + " </b>("), s"名前欄の先頭: $name")
    assert(name.endsWith(")<b>" + suffix), s"名前欄の末尾: $name")
  }

  private def check(s: Scenario)(body: Observation => Unit)(using munit.Location): Unit =
    test(s.name)(run(s).map(body))

  // ---- F01: 基本のスレ立て・返信（sage・名前付き・返信で題名を無視） ----

  // スレ立てではメール欄の sage を dat に残さず、headline も更新する
  check(create("create-web-sage", withFields(_, "mail" -> "sage"))) { o =>
    completed(o, NowKey, 1, "UTF-8")
    assertDat(o, CreateThread, DatExpectation.Appended(1))
    val fields = lastFields(o, CreateThread)
    assertName(fields(0), "名無しさん＠３ちゃんねる", " </b>(主)<b>")
    assertEquals(fields.drop(1), Vector("", PostedAt, " テスト本文 ", "テストスレ"))
    assertEquals(o.subjects("sample"), Vector("1700000000.dat<>テストスレ (1)"))
    assertEquals(o.r2("headline.txt"), CreatedHeadline)
  }

  check(create("create-sjis-sage", s => withFields(s.copy(sjis = true, headers = MonazillaUa), "mail" -> "sage"))) { o =>
    completed(o, NowKey, 1, "Shift_JIS")
    assertDat(o, CreateThread, DatExpectation.Appended(1))
    val fields = lastFields(o, CreateThread)
    assertName(fields(0), "名無しさん＠３ちゃんねる", " </b>(主)<b>")
    assertEquals(fields.drop(1), Vector("", PostedAt, " テスト本文 ", "テストスレ"))
    assertEquals(o.subjects("sample"), Vector("1700000000.dat<>テストスレ (1)"))
    assertEquals(o.r2("headline.txt"), CreatedHeadline)
  }

  // 名前欄は入力の名前になる。スレ立てのメール欄は dat に残さない
  check(create("create-web-named", withFields(_, "FROM" -> "名前", "mail" -> "メール"))) { o =>
    completed(o, NowKey, 1, "UTF-8")
    assertDat(o, CreateThread, DatExpectation.Appended(1))
    val fields = lastFields(o, CreateThread)
    assertName(fields(0), "名前", " </b>(主)<b>")
    assertEquals(fields.drop(1), Vector("", PostedAt, " テスト本文 ", "テストスレ"))
    assertEquals(o.subjects("sample"), Vector("1700000000.dat<>テストスレ (1)"))
    assertEquals(o.r2("headline.txt"), CreatedHeadline)
  }

  // 返信の sage は板の一覧の順を変えず（bump しない）、headline を作らない
  check(reply("reply-web-sage", withFields(_, "mail" -> "sage"))) { o =>
    completed(o, ExistingKey, 2, "UTF-8")
    assertDat(o, ExistingThread, DatExpectation.Appended(1))
    val fields = lastFields(o, ExistingThread)
    assertName(fields(0), "名無しさん＠３ちゃんねる", "")
    assertEquals(fields.drop(1), Vector("", PostedAt, " 返信本文 ", ""))
    assertEquals(o.subjects("sample"), NotBumpedSubjects)
    assertEquals(o.r2("headline.txt"), None)
  }

  check(reply("reply-sjis-sage", s => withFields(s.copy(sjis = true, headers = MonazillaUa), "mail" -> "sage"))) { o =>
    completed(o, ExistingKey, 2, "Shift_JIS")
    assertDat(o, ExistingThread, DatExpectation.Appended(1))
    val fields = lastFields(o, ExistingThread)
    assertName(fields(0), "名無しさん＠３ちゃんねる", "")
    assertEquals(fields.drop(1), Vector("", PostedAt, " 返信本文 ", ""))
    assertEquals(o.subjects("sample"), NotBumpedSubjects)
    assertEquals(o.r2("headline.txt"), None)
  }

  // 大文字の SAGE は sage として扱わない（bump し、headline を更新する）
  check(reply("reply-web-sage-upper", withFields(_, "mail" -> "SAGE"))) { o =>
    completed(o, ExistingKey, 2, "UTF-8")
    assertDat(o, ExistingThread, DatExpectation.Appended(1))
    val fields = lastFields(o, ExistingThread)
    assertName(fields(0), "名無しさん＠３ちゃんねる", "")
    assertEquals(fields.drop(1), Vector("", PostedAt, " 返信本文 ", ""))
    assertEquals(o.subjects("sample"), BumpedSubjects)
    assertEquals(o.r2("headline.txt"), ReplyHeadline)
  }

  // 返信の題名欄は無視し、dat の題名欄を空にする。既存スレの題名も変えない
  check(reply("reply-web-subject-ignored", withFields(_, "subject" -> "無視される題名"))) { o =>
    completed(o, ExistingKey, 2, "UTF-8")
    assertDat(o, ExistingThread, DatExpectation.Appended(1))
    val fields = lastFields(o, ExistingThread)
    assertEquals(fields(4), "")
    assertEquals(datFields(o.threads(ExistingThread).datLines.head)(4), "既存スレ")
    assertEquals(o.subjects("sample"), BumpedSubjects)
    assertEquals(o.r2("headline.txt"), ReplyHeadline)
  }

  test("PostingScenarioKit.lines は末尾の改行の後ろの空要素を含めず、空文字列を 0 行とする") {
    assertEquals(lines(""), Vector.empty)
    assertEquals(lines("a\n"), Vector("a"))
    assertEquals(lines("a\nb"), Vector("a", "b"))
    assertEquals(lines("\nabc\n"), Vector("", "abc"))
  }
}
