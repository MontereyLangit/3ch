package io._3ch.ch3.external.sql

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.typedarray.*

/** SQLに渡せる値 */
type SqlScalar = String | Int | Long | Double | Boolean | Vector[Byte]

/**
  * SQLに渡せる値
  *
  * NoneはNULLになる
  */
type SqlParam = SqlScalar | Option[SqlScalar]

/**
  * SQLに渡す値の変換
  */
object SqlParam {

  /**
    * JavaScriptの値に変換します
    *
    * Longは数値、真偽値は0・1、バイト列はUint8Arrayにする
    *
    * @param param SQLに渡す値
    * @return JavaScriptの値
    */
  def toJs(param: SqlParam): js.Any = param match {
    case None             => null
    case Some(value)      => scalar(value)
    case value: SqlScalar => scalar(value)
  }

  private def scalar(value: SqlScalar): js.Any = value match {
    case text: String     => text
    case flag: Boolean    => if (flag) 1 else 0
    case number: Double   => number // Scala.js では Int もここに来る
    case number: Long     => number.toDouble
    case bytes: Vector[?] => new Uint8Array(bytes.collect { case byte: Byte => (byte & 0xff).toShort }.toJSIterable)
    case number: Int      => number
  }
}
