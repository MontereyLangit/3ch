package io._3ch.bbs.external.sql

import scala.compiletime.{constValueTuple, summonAll}
import scala.deriving.Mirror
import scala.scalajs.js

/**
  * 行とcase classの変換
  *
  * フィールド名をスネークケースにしたものを列名とする
  * Durable ObjectのRPCでも同じ形の行を受け渡す
  *
  * @tparam A case classの型
  */
trait SqlRow[A] {

  /**
    * 列名
    *
    * フィールドの宣言順
    */
  val columns: Vector[String]

  /**
    * SQLに渡す値の並びにします
    *
    * 列名と同じ順
    *
    * @param value 行にする値
    * @return SQLに渡す値
    */
  def params(value: A): Vector[SqlParam]

  /**
    * 行を読みます
    *
    * @param row 行
    * @return 読んだ値
    * @throws IllegalStateException 列が無い、または値の形が合わない場合
    */
  def decode(row: js.Dictionary[js.Any]): A

  /**
    * RPCで渡す行にします
    *
    * @param value 値
    * @return 行
    */
  final def encode(value: A): js.Dictionary[js.Any] =
    js.Dictionary(columns.zip(params(value).map(SqlParam.toJs))*)
}

object SqlRow {

  /**
    * 型に対応する行の変換を取得します
    *
    * @param row 行の変換
    * @return 行の変換
    */
  def apply[A](using row: SqlRow[A]): SqlRow[A] = row

  /**
    * case classの定義から行の変換を作ります
    *
    * @param m case classの構造
    * @return 行の変換
    */
  inline def derived[A <: Product](using m: Mirror.ProductOf[A]): SqlRow[A] =
    product[A](
      constValueTuple[m.MirroredElemLabels].productIterator.map(_.toString).toVector,
      summonAll[Tuple.Map[m.MirroredElemTypes, SqlColumn]].productIterator.map(_.asInstanceOf[SqlColumn[Any]]).toVector,
      m
    )

  private def product[A <: Product](labels: Vector[String], fields: Vector[SqlColumn[Any]], mirror: Mirror.ProductOf[A]): SqlRow[A] =
    new SqlRow[A] {
      val columns: Vector[String] = labels.map(snakeCase)

      def params(value: A): Vector[SqlParam] =
        fields.zip(value.productIterator).map { case (field, element) => field.encode(element) }

      def decode(row: js.Dictionary[js.Any]): A = mirror.fromProduct(Tuple.fromArray(columns.zip(fields).map { case (name, field) =>
        row.get(name).flatMap(field.decode).getOrElse(throw new IllegalStateException(s"列 $name を読めません"))
      }.toArray))
    }

  private def snakeCase(name: String): String = name.flatMap(c => if (c.isUpper) s"_${c.toLower}" else c.toString)
}
