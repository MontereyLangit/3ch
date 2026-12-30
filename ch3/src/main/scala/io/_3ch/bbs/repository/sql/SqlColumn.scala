package io._3ch.bbs.repository.sql

import io._3ch.common.domain.{BoardId, ThreadKey}

import scala.scalajs.js

/**
  * 列の値とScalaの値の変換
  *
  * 列の値は表の制約で保証されている前提で読み、合わない値は例外にする
  *
  * @tparam A Scalaの型
  */
trait SqlColumn[A] {

  /** SQLに渡す値にします */
  def encode(value: A): SqlParam

  /** 列の値を読みます。形が合わなければNone */
  def decode(value: js.Any): Option[A]
}

object SqlColumn {

  /**
    * 列の変換を作ります
    *
    * @param to SQLに渡す値にする関数
    * @param from 列の値を読む部分関数
    * @return 列の変換
    */
  def of[A](to: A => SqlParam)(from: PartialFunction[Any, A]): SqlColumn[A] = new SqlColumn[A] {
    def encode(value: A): SqlParam = to(value)
    def decode(value: js.Any): Option[A] = from.lift(value)
  }

  /**
    * コードで保存する列挙型の変換を作ります
    *
    * @param values 列挙型の値
    * @param code 保存する値を返す関数
    * @return 列の変換
    */
  def coded[A](values: Array[A])(code: A => String): SqlColumn[A] = of[A](code)(Function.unlift {
    case text: String => values.find(code(_) == text)
    case _            => None
  })

  given SqlColumn[String] = of[String](identity) { case text: String => text }

  given SqlColumn[Int] = of[Int](identity) { case number: Int => number }

  given SqlColumn[Long] = of[Long](identity) { case number: Double => number.toLong }

  given SqlColumn[Boolean] = of[Boolean](identity) { case number: Int => number != 0 }

  /** D1は数値の配列、Durable ObjectはArrayBufferで返す */
  given SqlColumn[Vector[Byte]] = of[Vector[Byte]](identity) {
    case numbers: js.Array[?]              => numbers.iterator.collect { case number: Int => number.toByte }.toVector
    case buffer: js.typedarray.ArrayBuffer => new js.typedarray.Int8Array(buffer).toVector
    case bytes: js.typedarray.Uint8Array   => bytes.iterator.map(_.toByte).toVector
  }

  given SqlColumn[BoardId] = of[BoardId](_.value)(Function.unlift {
    case text: String => BoardId.create(text).toOption
    case _            => None
  })

  given SqlColumn[ThreadKey] = of[ThreadKey](_.value)(Function.unlift {
    case number: Double => ThreadKey.create(number.toLong).toOption
    case _              => None
  })

  given option[A](using column: SqlColumn[A]): SqlColumn[Option[A]] = new SqlColumn[Option[A]] {
    def encode(value: Option[A]): SqlParam = value.fold[SqlParam](None)(column.encode)
    def decode(value: js.Any): Option[Option[A]] = if (value == null) Some(None) else column.decode(value).map(Some(_))
  }
}
