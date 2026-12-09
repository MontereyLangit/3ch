package io._3ch.bbsclient.bbsmenu

import munit.FunSuite

class BbsMenuModelSuite extends FunSuite {
  import MenuNode.*

  private val nodes = Seq(
    Link("https://www.3ch.io/", "3chの入口"),
    Text("\n"),
    Heading("３ちゃんねる"),
    Text("\n"),
    Link("https://www.3ch.io/sample/", "サンプル板"),
    Link("https://www.3ch.io/news/", "ニュース速報"),
    Heading("他のサイト"),
    Heading("ゲーム"),
    Link("https://www.3ch.io/game/", "ゲーム総合"),
    Text("更新日 2026/10/5")
  )
  private val menu = BbsMenuModel.parse(nodes)

  test("parse: 見出しで区切って板を集め、先頭のリンクは見出しの無いグループにする") {
    assertEquals(menu.categories.map(_.title), Vector(None, Some("３ちゃんねる"), Some("ゲーム")))
    assertEquals(
      menu.categories(1).boards,
      Vector(Board("https://www.3ch.io/sample/", "サンプル板"), Board("https://www.3ch.io/news/", "ニュース速報"))
    )
    assertEquals(menu.boardCount, 3)
  }

  test("parse: 板の無い見出しは捨て、空白だけの文は無視して更新日を notice に残す") {
    assert(!menu.categories.exists(_.title.contains("他のサイト")))
    assertEquals(menu.notice, "更新日 2026/10/5")
  }

  test("parse: 何も無ければ空の一覧になる") {
    assertEquals(BbsMenuModel.parse(Nil), Menu(Vector.empty, ""))
  }

  test("normalize: 全角半角・大文字小文字・カタカナを寄せる") {
    assertEquals(BbsMenuModel.normalize("ＮＥＷＳ"), "news")
    assertEquals(BbsMenuModel.normalize("ゲーム"), BbsMenuModel.normalize("げーむ"))
  }

  test("filter: 語が空なら全体、語があれば板名か板のパスが一致する板だけを残す") {
    assertEquals(BbsMenuModel.filter(menu, "  "), menu)
    val byName = BbsMenuModel.filter(menu, "ニュース")
    assertEquals(byName.categories.flatMap(_.boards.map(_.name)).filter(_ != "3chの入口"), Vector("ニュース速報"))
    val bySlug = BbsMenuModel.filter(menu, "NEWS")
    assertEquals(bySlug.boardCount, 1)
  }

  test("filter: 空白で区切った語はすべて満たす必要があり、一致の無いカテゴリは外れる") {
    assertEquals(BbsMenuModel.filter(menu, "サンプル 板").boardCount, 1)
    assertEquals(BbsMenuModel.filter(menu, "サンプル ゲーム").boardCount, 0)
    assertEquals(BbsMenuModel.filter(menu, "ゲーム").categories.flatMap(_.title), Vector("ゲーム"))
  }

  test("filter: 見出しの無い先頭グループ（サイトへのリンク）は絞り込まない") {
    assertEquals(BbsMenuModel.filter(menu, "ゲーム").categories.head.title, None)
    assertEquals(BbsMenuModel.filter(menu, "存在しない").categories.map(_.title), Vector(None))
  }

  test("slug: URL の最後の階層を返し、取り出せなければ空文字") {
    assertEquals(BbsMenuModel.slug("https://www.3ch.io/sample/"), "sample")
    assertEquals(BbsMenuModel.slug("https://"), "")
  }

  test("toggle と isOpen: 閉じたカテゴリは閉じる、絞り込み中は閉じていても開く") {
    val closed = BbsMenuModel.toggle(Set.empty, "ゲーム")
    assertEquals(closed, Set("ゲーム"))
    assert(!BbsMenuModel.isOpen(closed, Some("ゲーム"), ""))
    assert(BbsMenuModel.isOpen(closed, Some("ゲーム"), "ゲーム"))
    assert(BbsMenuModel.isOpen(closed, Some("ニュース"), ""))
    assert(BbsMenuModel.isOpen(closed, None, ""))
    assertEquals(BbsMenuModel.toggle(closed, "ゲーム"), Set.empty[String])
  }

  test("encode と decode: 保存した開閉状態を読み戻せる。空文字や空行は無視する") {
    val state = Set("ゲーム", "３ちゃんねる")
    assertEquals(BbsMenuModel.decode(BbsMenuModel.encode(state)), state)
    assertEquals(BbsMenuModel.decode(""), Set.empty[String])
    assertEquals(BbsMenuModel.decode("\n\nゲーム\n"), Set("ゲーム"))
  }
}
