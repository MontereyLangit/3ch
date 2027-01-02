package io._3ch.ch3.external.sql

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.repository.impl.EntityRows.given
import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}
import munit.FunSuite

import scala.scalajs.js

class SqlRowSuite extends FunSuite {
  private val board = BoardId.create("news").toOption.get
  private val key = ThreadKey.create(1797724800L).toOption.get

  test("フィールド名をスネークケースの列名にする") {
    assertEquals(
      SqlRow[Thread].columns,
      Vector("board_id", "thread_key", "subject", "creater_id", "resnum", "pv", "ccu", "status", "last_posted_at")
    )
    assertEquals(SqlText.columns[ThreadMeta]("m"), "m.pv_count, m.status")
  }

  test("行にして読み戻すと同じ値になる") {
    val thread = Thread(board, key, ThreadTitle.create("題名").toOption.get, None, 3, 10, 1, ThreadStatus.Stopped, 1797724800123L)
    val row = SqlRow[Thread].encode(thread)
    assertEquals(row("status"), "stopped": js.Any)
    assertEquals(row("creater_id"), null: js.Any)
    assertEquals(row("last_posted_at"), 1797724800123d: js.Any)
    assertEquals(SqlRow[Thread].decode(row), thread)

    val exists = AccountAuthState("a", AccountStatus.Active, 3, Some("u"), hasClientId = false, hasEmail = true, 0, None)
    assertEquals(SqlRow[AccountAuthState].decode(SqlRow[AccountAuthState].encode(exists)), exists)

    val signing = ActorKey("k", "a", "pem", Some(Vector[Byte](0, 1, -1, -128)), 1L, None)
    assertEquals(SqlRow[ActorKey].decode(SqlRow[ActorKey].encode(signing)), signing)
  }

  test("権限の対象の板は並べ替えたコンマ区切りで保存し、全板はNULLにする") {
    def role(boards: String*): AccountRole =
      AccountRole("r", "a", Role.Deleter, boards.toVector.flatMap(BoardId.create(_).toOption), 1L)
    assertEquals(SqlRow[AccountRole].encode(role("news", "live", "news"))("target_boards"), "live,news": js.Any)
    assertEquals(SqlRow[AccountRole].encode(role())("target_boards"), null: js.Any)
    assertEquals(SqlRow[AccountRole].decode(SqlRow[AccountRole].encode(role("live", "news"))), role("live", "news"))
    assertEquals(SqlRow[AccountRole].decode(SqlRow[AccountRole].encode(role())), role())
  }

  test("列が無い行、未知のコード、不正な板IDは読み込みに失敗する") {
    val row = SqlRow[ThreadMeta].encode(ThreadMeta(1, ThreadStatus.Active))
    row("status") = "unknown"
    intercept[IllegalStateException](SqlRow[ThreadMeta].decode(row))
    row -= "status"
    intercept[IllegalStateException](SqlRow[ThreadMeta].decode(row))
    intercept[IllegalStateException](SqlRow[BoardMenuEntry].decode(js.Dictionary[js.Any](
      "category_id" -> 1,
      "category_name" -> "c",
      "board_id" -> "a/b",
      "title" -> "t"
    )))
  }
}
