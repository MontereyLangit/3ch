package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BbsSettings, BoardId}
import munit.FunSuite

class BoardSuite extends FunSuite {
  private def picture(value: String): Option[String] =
    Board.create(BoardId.create("news").toOption.get, BbsSettings.parse(s"BBS_TITLE_PICTURE=$value", "\n"), "", 0L).titlePicture

  test("看板画像は、httpsのURLかサイト内のパスだけを使う") {
    for (value <- Seq("/static/a.png", "https://img.example/a.png?b=c")) assertEquals(picture(value), Some(value))
    for (value <- Seq("", "//evil.example/a.png", "http://img.example/a.png", "javascript:alert(1)", "/a b.png"))
      assertEquals(picture(value), None)
  }
}
