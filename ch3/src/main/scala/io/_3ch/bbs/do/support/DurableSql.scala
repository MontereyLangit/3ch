package io._3ch.bbs.durable.support

import io._3ch.bbs.external.cloudflare.DurableObjectStorage
import io._3ch.bbs.external.sql.{SqlColumn, SqlParam, SqlRow, SqlText, SqlValue}

import scala.scalajs.js

/**
  * Durable ObjectのSQLiteでのSQLの実行
  *
  * 同期で実行し、SQLの失敗は例外になる
  *
  * @param storage Durable Objectのストレージ
  */
final class DurableSql(storage: DurableObjectStorage) {

  /**
    * 行をすべて取得します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 行
    */
  def all[A](query: String, params: SqlParam*)(using row: SqlRow[A]): Vector[A] = run(query, params).map(row.decode)

  /**
    * 先頭の列だけを取得します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    * @return 先頭の列の値
    */
  def values[A](query: String, params: SqlParam*)(using column: SqlColumn[A]): Vector[A] = run(query, params).map(SqlValue.first(_))

  /**
    * 書き込みを実行します
    *
    * @param query SQL
    * @param params ?1 から順に渡す値
    */
  def execute(query: String, params: SqlParam*): Unit = {
    val _ = run(query, params)
  }

  /**
    * 1行を追加します
    *
    * @param table 表名
    * @param value 追加する行
    * @param extra 行の定義に無い列とその値
    * @param suffix ON CONFLICT などの続き
    */
  def insert[A](table: String, value: A, extra: Seq[(String, SqlParam)] = Nil, suffix: String = "")(using SqlRow[A]): Unit = {
    val (query, params) = SqlText.insert(table, value, extra, suffix)
    execute(query, params*)
  }

  /**
    * 処理を1つのトランザクションで実行します
    *
    * @param body 処理。例外を投げるとロールバックする
    * @return 処理の結果
    */
  def transaction[A](body: => A): A = storage.transactionSync(() => body)

  private def run(query: String, params: Seq[SqlParam]): Vector[js.Dictionary[js.Any]] =
    storage.sql.exec(query, params.map(SqlParam.toJs)*).toArray().toVector
}
