package io._3ch.ch3.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.required

import scala.scalajs.js

/**
  * BbsMenuJsのprops
  *
  * 左メニューとフッターのリンクを専ブラが板と取り違えないように、データとして渡してブラウザで描画する
  */
trait BbsMenuProps extends js.Object {

  /** サーバーが描画した共通フッターのHTML */
  val footerHtml: String

  /** 左メニューのprops */
  val header: SiteHeaderProps
}

/**
  * BbsMenuJsのpropsの検証
  */
object BbsMenuProps {

  /** propsの項目 */
  val fields: List[JsField] = List(required("footerHtml", JsKind.Str), required("header", JsKind.Obj(SiteHeaderProps.fields)))

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, BbsMenuProps] = JsShape.validate(raw, fields)
}

/**
  * サーバーが空のまま出し、BbsMenuJsが中身を描画する枠のid
  */
object BbsMenuFrame {

  /** パンくずリスト */
  val Path = "bbsmenu-path"

  /** 右サイドバー */
  val Side = "bbsmenu-side"

  /** フッター */
  val Footer = "bbsmenu-footer"
}
