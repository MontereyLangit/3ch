package io._3ch.bbsclient.account

import scala.scalajs.js
import scala.util.Try

/**
  * API応答のJSONオブジェクト
  *
  * 型が違う項目は、無いものとして読む
  *
  * @param values JSONオブジェクトの項目
  */
private[bbsclient] final class ResponseJson private (values: js.Dictionary[js.Any]) {

  /**
    * 文字列の項目を返します
    *
    * @param name 項目名
    * @return 項目の値
    */
  def find(name: String): Option[String] =
    values.get(name).filter(value => js.typeOf(value) == "string").map(_.asInstanceOf[String])

  /**
    * 文字列の項目を返します
    *
    * 無ければ空文字列
    *
    * @param name 項目名
    * @return 項目の値
    */
  def text(name: String): String = find(name).getOrElse("")

  /**
    * 数値の項目を返します
    *
    * @param name 項目名
    * @return 項目の値
    */
  def findNumber(name: String): Option[Double] =
    values.get(name).filter(value => js.typeOf(value) == "number").map(_.asInstanceOf[Double])

  /**
    * 数値の項目を返します
    *
    * 無ければ0
    *
    * @param name 項目名
    * @return 項目の値
    */
  def number(name: String): Double = findNumber(name).getOrElse(0)

  /**
    * 真偽値の項目を返します
    *
    * 無ければfalse
    *
    * @param name 項目名
    * @return 項目の値
    */
  def boolean(name: String): Boolean = values.get(name).contains(true)

  /**
    * オブジェクトの項目を返します
    *
    * @param name 項目名
    * @return 項目の値
    */
  def child(name: String): Option[ResponseJson] = values.get(name).flatMap(ResponseJson.of)

  /**
    * 指定した配列のオブジェクトを返します
    *
    * 無ければ空
    *
    * @param name 項目名
    * @return 配列のうちオブジェクトの要素
    */
  def list(name: String): List[ResponseJson] =
    values.get(name).filter(js.Array.isArray(_)).fold(Nil)(_.asInstanceOf[js.Array[js.Any]].toList.flatMap(ResponseJson.of(_).toList))
}

/**
  * [[ResponseJson]]の生成
  */
private[bbsclient] object ResponseJson {

  /**
    * API応答をJSONオブジェクトとして解析します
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
