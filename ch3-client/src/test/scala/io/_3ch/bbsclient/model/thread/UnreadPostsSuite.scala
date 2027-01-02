package io._3ch.bbsclient.model.thread

class UnreadPostsSuite extends munit.FunSuite {
  private def select(total: Int, seen: Option[Int], earlier: Int = 0): (Int, Seq[Int], Seq[Int], Int, Seq[Int]) = {
    val rows = ThreadRows.parse("n<><>d<>m<>\n" * total).rows
    val posts = UnreadPosts.select(rows, 3, seen, earlier)
    (posts.omitted, posts.read.map(_.number), posts.unread.map(_.number), posts.folded.size, posts.tail.map(_.number))
  }

  test("未読が多ければ、既読の最後の1件と、未読の最初と最後の3件を出して間を折りたたむ") {
    assertEquals(select(180, Some(160)), (158, Seq(160), Seq(161, 162, 163), 14, Seq(178, 179, 180)))
    assertEquals(select(180, Some(160), earlier = 2), (156, Seq(158, 159, 160), Seq(161, 162, 163), 14, Seq(178, 179, 180)))
  }

  test("未読が6件以下なら折りたたまず、既読と合わせて3件以上を出す") {
    assertEquals(select(20, Some(14)), (12, Seq(14), 15 to 20, 0, Nil))
    assertEquals(select(20, Some(17)), (15, Seq(17), 18 to 20, 0, Nil))
    assertEquals(select(20, Some(19)), (16, Seq(18, 19), Seq(20), 0, Nil))
    assertEquals(select(3, Some(1)), (0, Nil, Seq(2, 3), 0, Nil))
  }

  test("未読が無いか、未読を分けない場合は、最新の3件を出す") {
    assertEquals(select(20, Some(20)), (16, 18 to 20, Nil, 0, Nil))
    assertEquals(select(20, None), (16, 18 to 20, Nil, 0, Nil))
    assertEquals(select(0, Some(5)), (0, Nil, Nil, 0, Nil))
  }
}
