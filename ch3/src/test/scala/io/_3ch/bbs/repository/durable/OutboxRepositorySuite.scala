package io._3ch.bbs.repository.durable

import io._3ch.bbs.domain.entity.OutboxEvent
import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.bbs.durable.schema.{AccountSchema, DurableSchema}
import io._3ch.bbs.repository.sql.DurableSql
import munit.FunSuite

class OutboxRepositorySuite extends FunSuite {

  test("送る時刻になったイベントを早い順に返し、失敗したら次の時刻まで返さない") {
    val sql = new DurableSql(new SqliteTestKit.SqliteState().state.storage)
    DurableSchema.migrate(sql, AccountSchema.migrations)
    val outbox = new OutboxRepository(sql)
    val event = OutboxEvent("e1", "session_log", "{}", 10, 10, 0)
    assertEquals(outbox.nextAttemptAt(), None)
    outbox.insert(event)
    outbox.insert(event.copy(id = "e2", nextAttemptAt = 5))
    outbox.insert(event.copy(id = "e3", nextAttemptAt = 50))
    assertEquals(outbox.findDue(10, 10).map(_.id), Vector("e2", "e1"))
    outbox.retryAt("e2", 60)
    outbox.delete("e1")
    assertEquals(outbox.findDue(10, 10), Vector.empty)
    assertEquals(outbox.nextAttemptAt(), Some(50L))
    assertEquals(outbox.findDue(60, 10).map(e => (e.id, e.attempts)), Vector(("e3", 0), ("e2", 1)))
  }
}
