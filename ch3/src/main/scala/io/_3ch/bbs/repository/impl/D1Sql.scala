package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.cloudflare.{D1Database, D1PreparedStatement, D1Result}
import io._3ch.bbs.external.sql.{SqlColumn, SqlParam, SqlRow, SqlText, SqlValue}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * D1でのSQLの実行
  *
  * SQLの失敗はFutureの失敗になる
  *
  * @param database D1データベース
  */
final class D1Sql(database: D1Database) {

  /**
    * 行をすべて取得します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 行
    */
  def all[A](query: String, params: SqlParam*)(using row: SqlRow[A]): Future[Vector[A]] =
    run(query, params).map(_.results.toVector.map(row.decode))

  /**
    * 先頭の1行を取得します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 先頭の行
    */
  def first[A](query: String, params: SqlParam*)(using SqlRow[A]): Future[Option[A]] = all[A](query, params*).map(_.headOption)

  /**
    * 先頭の列だけを取得します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 先頭の列の値
    */
  def values[A](query: String, params: SqlParam*)(using column: SqlColumn[A]): Future[Vector[A]] =
    run(query, params).map(_.results.toVector.map(SqlValue.first(_)))

  /**
    * 書き込みを実行します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 変更した行数
    */
  def execute(query: String, params: SqlParam*): Future[Int] = run(query, params).map(_.meta.changes)

  /**
    * 1行を追加します
    *
    * @param table 表名
    * @param value 追加する行
    * @param extra 行の定義に無い列とその値
    * @param suffix ON CONFLICT などの続き
    * @return 変更した行数
    */
  def insert[A](table: String, value: A, extra: Seq[(String, SqlParam)] = Nil, suffix: String = "")(using SqlRow[A]): Future[Int] = {
    val (query, params) = SqlText.insert(table, value, extra, suffix)
    execute(query, params*)
  }

  /**
    * 複数の書き込みを1つのトランザクションで実行します
    *
    * 1つでも失敗すると、すべて取り消してFutureの失敗にする
    *
    * @param statements SQLと値の組
    * @return それぞれが変更した行数
    */
  def batch(statements: (String, Seq[SqlParam])*): Future[Vector[Int]] =
    database.batch(statements.map { case (query, params) => prepare(query, params) }.toJSArray).toFuture.map(_.toVector.map(_.meta.changes))

  private def prepare(query: String, params: Seq[SqlParam]): D1PreparedStatement = {
    val statement = database.prepare(query)
    if (params.isEmpty) statement else statement.bind(params.map(SqlParam.toJs)*)
  }

  private def run(query: String, params: Seq[SqlParam]): Future[D1Result] = prepare(query, params).all().toFuture
}
