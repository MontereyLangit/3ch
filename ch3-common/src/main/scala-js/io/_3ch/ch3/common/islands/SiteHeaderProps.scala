package io._3ch.ch3.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.required

import scala.scalajs.js

/**
  * 左メニューの板一覧の1件
  */
trait MenuBoardProps extends js.Object {

  /** 板のURL */
  val url: String

  /** 板名 */
  val title: String
}

/**
  * SiteHeaderJsのprops
  */
trait SiteHeaderProps extends js.Object {

  /** 左メニューに出す掲載順の板 */
  val boards: js.Array[MenuBoardProps]
}

/**
  * SiteHeaderJsのpropsの検証
  */
object SiteHeaderProps {

  /** 板1件の検証規則 */
  private val board = JsKind.Obj(List("url", "title").map(required(_, JsKind.Str)))

  /** propsの項目 */
  val fields: List[JsField] = List(required("boards", JsKind.Arr(board)))

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, SiteHeaderProps] = JsShape.validate(raw, fields)
}
