package io._3ch.bbs.handler.posting

import munit.FunSuite
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
 * Monazilla の通信互換（応答のバイト列・ヘッダ・dat 行・subject 行）を少数の golden（tests/golden/posting）で固定する。
 * 更新は外部契約が変わるときだけ行う（docs/posting-regression-tests.md）。UpdateTargets に更新する golden の名前を書き、
 * `sbt "bbs/testOnly io._3ch.bbs.handler.posting.PostingProtocolGoldenSuite -- --include-tags=update-golden"` を実行する
 */
class PostingProtocolGoldenSuite extends FunSuite {
  import PostingScenarioKit.*

  private val UpdateGolden = new munit.Tag("update-golden")

  /** 更新する golden の名前。全件の再生成をしないため名前で指定し、更新後は空に戻す */
  private val UpdateTargets: Set[String] = Set.empty

  /**
   * golden のケース。thread は golden の dat と subject を読む `<board>/<threadKey>`、otherKey は書き込まれないスレッド。
   * headline は保存表現（R2）なので golden に入れず、明示アサーションで確かめる
   */
  private final case class GoldenCase(scenario: Scenario, board: String, threadKey: String, resNum: Int, otherKey: String, headline: String)

  private val CreatedHeadline = "1700000000\nsample<>sample＠3ch掲示板<>1700000000<>1700000000<>テスト本文\n"
  private val ReplyHeadline = "1700000000\nsample<>sample＠3ch掲示板<>1700000000<>1699990000<>返信本文\n"

  private val cases: Seq[GoldenCase] = Seq(
    GoldenCase(create("create-web"), "sample", NowKey, 1, ExistingKey, CreatedHeadline),
    GoldenCase(create("create-sjis", _.copy(sjis = true, headers = MonazillaUa)), "sample", NowKey, 1, ExistingKey, CreatedHeadline),
    GoldenCase(reply("reply-web"), "sample", ExistingKey, 2, NowKey, ReplyHeadline),
    GoldenCase(reply("reply-sjis", _.copy(sjis = true, headers = MonazillaUa)), "sample", ExistingKey, 2, NowKey, ReplyHeadline)
  )

  private def file(name: String): String = PostingPath.join(repositoryRoot, "tests", "golden", "posting", name + ".json")

  /** 実行し、共通の確認（応答の分類・content-length・dat の追記・他のスレッド・headline）をしてから golden の文字列にする */
  private def render(c: GoldenCase)(using munit.Location): Future[String] =
    run(c.scenario).map { observation =>
      val response = observation.response.fold(e => fail(s"例外で終わった: $e"), identity)
      assertEquals(outcome(response), PostingOutcome.CompletionResponse(c.threadKey, c.resNum))
      assertContentLength(response)
      assertDat(observation, s"${c.board}/${c.threadKey}", DatExpectation.Appended(1))
      assertDat(observation, s"${c.board}/${c.otherKey}", DatExpectation.Appended(0))
      assertEquals(observation.r2("headline.txt"), Some(c.headline))
      ProtocolGolden.from(c.scenario.name, observation, c.board, c.threadKey).fold(fail(_), ProtocolGolden.render)
    }

  private var verified = false

  assertEquals(cases.map(_.scenario.name).distinct.size, cases.size)

  cases.foreach { c =>
    test(c.scenario.name) {
      verified = true
      render(c).map { actual =>
        if !PostingFs.existsSync(file(c.scenario.name)) then fail(s"golden がない: ${file(c.scenario.name)}")
        assertEquals(actual, PostingFs.readFileSync(file(c.scenario.name), "utf8"))
      }
    }
  }

  test("update-golden".tag(UpdateGolden)) {
    if verified then Future.unit
    else {
      val unknown = UpdateTargets -- cases.map(_.scenario.name)
      if UpdateTargets.isEmpty then fail("UpdateTargets に更新する golden の名前を書く")
      if unknown.nonEmpty then fail(s"golden のケースに無い名前: ${unknown.mkString(", ")}")
      PostingFs.mkdirSync(PostingPath.join(repositoryRoot, "tests", "golden", "posting"), js.Dynamic.literal(recursive = true))
      cases.filter(c => UpdateTargets.contains(c.scenario.name)).foldLeft(Future.unit) { (acc, c) =>
        acc.flatMap(_ => render(c)).map(text => PostingFs.writeFileSync(file(c.scenario.name), text, "utf8"))
      }
    }
  }

  test("ProtocolGolden.maskIdentifier は識別子の形の値だけを置き換える") {
    val id = "名無し </b>(JP.Tw.fv wA-4bf50373e5a55843)<b> </b>(主)<b><><>2023/11/15(水) 07:13:20<> 本文 <>"
    assertEquals(
      ProtocolGolden.maskIdentifier(id),
      "名無し </b>(<識別子>)<b> </b>(主)<b><><>2023/11/15(水) 07:13:20<> 本文 <>"
    )
    val cap = "つよいキャップ ★ </b>(★)<b><><>2023/11/15(水) 07:13:20<> 本文 <>"
    assertEquals(ProtocolGolden.maskIdentifier(cap), cap)
    val inMessage = "名無し<><>2023/11/15(水) 07:13:20<> </b>(JP.Tw.fv wA-4bf50373e5a55843)<b> <>"
    assertEquals(ProtocolGolden.maskIdentifier(inMessage), inMessage)
  }
}
