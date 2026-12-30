package io._3ch.bbs.durable.schema

import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.bbs.durable.support.DurableSql
import munit.FunSuite

/** migrations/ と do/schema/ が docs/bd/DDL.sql と一致することと、DO のマイグレーションの適用を確かめる */
class SchemaSuite extends FunSuite {

  private def designed(section: String): Vector[(String, String)] =
    SqliteTestKit.schemaOf(SqliteTestKit.open(Seq(SqliteTestKit.ddlSections(section))))

  for ((section, name) <- Seq("BBS D1" -> "bbs", "PHOEBE D1" -> "phoebe", "ACTIVITYPUB D1" -> "activitypub", "LOGGING D1" -> "logging"))
    test(s"migrations/$name は DDL.sql の $section と一致する") {
      val actual = SqliteTestKit.schemaOf(SqliteTestKit.open(SqliteTestKit.migrations(name)))
      assert(actual.nonEmpty)
      assertEquals(actual, designed(section))
    }

  for (
    (section, migrations) <-
      Seq("Board DO" -> BoardSchema.migrations, "Thread DO" -> ThreadSchema.migrations, "Account DO" -> AccountSchema.migrations)
  )
    test(s"$section のスキーマは DDL.sql と一致し、二度適用しても変わらない") {
      val state = new SqliteTestKit.SqliteState()
      val sql = new DurableSql(state.state.storage)
      DurableSchema.migrate(sql, migrations)
      DurableSchema.migrate(sql, migrations)
      val actual = SqliteTestKit.schemaOf(state.db)
      assert(actual.nonEmpty)
      assertEquals(actual, designed(s"$section (SQLite Backend Storage)"))
    }

  test("追加したマイグレーションだけを適用し、失敗したものは取り消す") {
    val sql = new DurableSql(new SqliteTestKit.SqliteState().state.storage)
    val first = "CREATE TABLE a (id INTEGER);"
    DurableSchema.migrate(sql, Vector(first))
    intercept[Throwable](DurableSchema.migrate(sql, Vector(first, "CREATE TABLE b (id INTEGER); CREATE TABLE a (id INTEGER);")))
    DurableSchema.migrate(sql, Vector(first, "CREATE TABLE b (id INTEGER); CREATE TABLE c (id INTEGER);"))
    assertEquals(sql.values[Int]("SELECT count(*) AS n FROM _sql_schema_migrations"), Vector(2))
  }
}
