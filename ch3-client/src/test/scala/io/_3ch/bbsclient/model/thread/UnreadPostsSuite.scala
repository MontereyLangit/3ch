package io._3ch.bbsclient.model.thread

class UnreadPostsSuite extends munit.FunSuite {
  private def select(total: Int, seen: Option[Int], earlier: Int = 0): (Int, Seq[Int], Int, Seq[Int]) = {
    val rows = ThreadRows.parse("n<><>d<>m<>\n" * total).rows
    val posts = UnreadPosts.select(rows, 3, seen, earlier)
    (posts.omitted, posts.head.map(_.number), posts.folded.size, posts.tail.map(_.number))
  }

  test("未読が多ければ、最初と最後の3件を出して間を折りたたむ") {
    assertEquals(select(180, Some(160)), (159, Seq(161, 162, 163), 14, Seq(178, 179, 180)))
    assertEquals(select(180, Some(160), earlier = 2), (157, Seq(159, 160, 161, 162, 163), 14, Seq(178, 179, 180)))
  }

  test("未読が6件以下なら折りたたまず、3件より少なければ最新の3件を出す") {
    assertEquals(select(20, Some(14)), (13, 15 to 20, 0, Nil))
    assertEquals(select(20, Some(19)), (16, 18 to 20, 0, Nil))
    assertEquals(select(20, None), (16, 18 to 20, 0, Nil))
    assertEquals(select(2, Some(0)), (0, Seq(2), 0, Nil))
  }

  test("レスが無ければ何も出さない") {
    assertEquals(select(0, Some(5)), (0, Nil, 0, Nil))
  }
}
