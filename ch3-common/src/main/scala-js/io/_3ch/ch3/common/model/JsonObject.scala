package io._3ch.ch3.common.model

import scala.scalajs.js
import scala.util.Try

/**
  * 外部から受け取ったJSONのオブジェクト
  *
  * 型の合わない項目は、無い項目と同じ扱いにする
  *
  * @param fields 項目
  */
final class JsonObject private (fields: js.Dictionary[js.Any]) {

  /**
    * 文字列の項目を読みます
    *
    * @param name 項目名
    * @return 値
    */
  def text(name: String): Option[String] = field(name).collect { case value: String => value }

  /**
    * 有限の数値の項目を読みます
    *
    * @param name 項目名
    * @return 値
    */
  def number(name: String): Option[Double] = field(name).collect { case value: Double if value.isFinite => value }

  /**
    * 真偽値の項目を読みます
    *
    * @param name 項目名
    * @return 値
    */
  def boolean(name: String): Option[Boolean] = field(name).collect { case value: Boolean => value }

  /**
    * オブジェクトの項目を読みます
    *
    * @param name 項目名
    * @return 値
    */
  def child(name: String): Option[JsonObject] = field(name).flatMap(JsonObject.of)

  /**
    * オブジェクトの配列の項目を読みます
    *
    * オブジェクトでない要素は除く
    *
    * @param name 項目名
    * @return 値
    */
  def children(name: String): Vector[JsonObject] =
    field(name).collect { case values: js.Array[?] => values.toVector.flatMap(JsonObject.of(_).toList) }.getOrElse(Vector.empty)

  /**
    * 文字列か文字列の配列の項目を読みます
    *
    * 文字列でない要素は除く
    *
    * @param name 項目名
    * @return 値
    */
  def texts(name: String): Vector[String] = field(name).collect {
    case value: String       => Vector(value)
    case values: js.Array[?] => values.toVector.collect { case value: String => value }
  }.getOrElse(Vector.empty)

  /**
    * JSONの文字列にします
    *
    * @return JSON
    */
  def stringify: String = js.JSON.stringify(fields)

  private def field(name: String): Option[Any] = fields.get(name).filter(_ != null)
}

/**
  * JSONのオブジェクトの読み込み
  */
object JsonObject {

  /** 項目の無いオブジェクト */
  val empty: JsonObject = new JsonObject(js.Dictionary.empty)

  /**
    * JSONの文字列を読みます
    *
    * JSONとして読めない文字列と、オブジェクト以外はNone
    *
    * @param text JSON
    * @return オブジェクト
    */
  def parse(text: String): Option[JsonObject] = Try[Any](js.JSON.parse(text)).toOption.flatMap(of)

  private def of(value: Any): Option[JsonObject] =
    Option.when(value != null && js.typeOf(value.asInstanceOf[js.Any]) == "object" && !js.Array.isArray(value.asInstanceOf[js.Any]))(
      new JsonObject(value.asInstanceOf[js.Dictionary[js.Any]])
    )
}
