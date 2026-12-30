package io._3ch.bbsclient.account

import scala.scalajs.js
import scala.util.Try

/**
  * APIの応答のJSONオブジェクト
  *
  * 型が違う項目は、無いものとして読む
  */
private[account] final class ResponseJson private (values: js.Dictionary[js.Any]) {

  /** 文字列の項目 */
  def find(name: String): Option[String] =
    values.get(name).filter(value => js.typeOf(value) == "string").map(_.asInstanceOf[String])

  /** 文字列の項目。無ければ空文字列 */
  def text(name: String): String = find(name).getOrElse("")

  /** 数値の項目 */
  def findNumber(name: String): Option[Double] =
    values.get(name).filter(value => js.typeOf(value) == "number").map(_.asInstanceOf[Double])

  /** 数値の項目。無ければ0 */
  def number(name: String): Double = findNumber(name).getOrElse(0)

  /** 真偽値の項目。無ければfalse */
  def boolean(name: String): Boolean = values.get(name).contains(true)

  /** オブジェクトの項目 */
  def child(name: String): Option[ResponseJson] = values.get(name).flatMap(ResponseJson.of)

  /** オブジェクトの配列の項目。無ければ空 */
  def list(name: String): List[ResponseJson] =
    values.get(name).filter(js.Array.isArray(_)).fold(Nil)(_.asInstanceOf[js.Array[js.Any]].toList.flatMap(ResponseJson.of(_).toList))
}

private[account] object ResponseJson {

  /**
    * JSONのオブジェクトを読みます
    *
    * @param raw 応答の本文
    * @return オブジェクト
    */
  def parse(raw: String): Option[ResponseJson] = Try(js.JSON.parse(raw).asInstanceOf[js.Any]).toOption.flatMap(of)

  private def of(value: js.Any): Option[ResponseJson] =
    Option.when(value != null && js.typeOf(value) == "object" && !js.Array.isArray(value))(
      new ResponseJson(value.asInstanceOf[js.Dictionary[js.Any]])
    )
}
