package io._3ch.bbs.durable.schema

import io._3ch.bbs.durable.support.DurableSql

/**
  * Durable ObjectのSQLiteスキーマの適用
  */
object DurableSchema {

  /**
    * まだ適用していないマイグレーションを順に適用します
    *
    * 適用済みの数は _sql_schema_migrations に記録する
    * 途中で失敗した場合は、そのマイグレーションを取り消して例外を投げる
    *
    * @param sql Durable ObjectのSQLite
    * @param migrations 適用順に並べたマイグレーション
    */
  def migrate(sql: DurableSql, migrations: Vector[String]): Unit = {
    sql.execute("CREATE TABLE IF NOT EXISTS _sql_schema_migrations (id INTEGER PRIMARY KEY)")
    val applied = sql.values[Int]("SELECT count(*) AS n FROM _sql_schema_migrations").headOption.getOrElse(0)
    migrations.zipWithIndex.drop(applied).foreach { case (migration, index) =>
      sql.transaction {
        sql.execute(migration)
        sql.execute("INSERT INTO _sql_schema_migrations(id) VALUES (?1)", index + 1)
      }
    }
  }
}
