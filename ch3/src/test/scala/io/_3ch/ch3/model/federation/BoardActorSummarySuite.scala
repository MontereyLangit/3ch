package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.{ActorType, Board}
import io._3ch.ch3.model.federation.FederationTestKit.*
import io._3ch.ch3.common.model.BbsSettings

class BoardActorSummarySuite extends munit.FunSuite {
  private def summary(title: String, head: String, kind: ActorType): String =
    FederatedText.fromHtml(BoardActorSummary.create(Board.create(news, BbsSettings.parse(s"BBS_TITLE=$title", "\n"), head, T), kind, site))

  test("板の自己紹介は、案内とタグを除いたhead.txtにする") {
    assertEquals(
      summary("ニュース", "<b>仲良く</b><br><script>alert(1)</script><a href=\"https://a.example/\">規約</a>&lt;重要&gt;", ActorType.BoardGroup),
      """2ch型掲示板『３ちゃんねる』（3ch.example）のニュース板
        |フォローすると新しいスレッドが届きます。
        |スレッドに返信すると、掲示板に書き込めます。
        |返信内容は３ちゃんねるにも配送されます。
        |
        |板概要・ローカルルール：
        |仲良く
        |規約 https://a.example/ <重要>""".stripMargin
    )
  }

  test("板名が板で終われば重ねず、head.txtが空なら見出しを出さない") {
    val text = summary("ニュース板", " <br> ", ActorType.BoardGroup)
    assert(text.contains("のニュース板\n"), text)
    assert(!text.contains("ローカルルール"), text)
  }

  test("名無しの自己紹介は、板のアカウント名とミュートの方法を書く") {
    val text = summary("ニュース", "規約", ActorType.BoardAnonymous)
    assert(text.startsWith("2ch型掲示板『３ちゃんねる』（3ch.example）のニュース板（@bbs_news@3ch.example）の名無し\nニュース板の名無し投稿は"), text)
    assert(text.contains("ミュートワード") && !text.contains("規約"), text)
  }
}
