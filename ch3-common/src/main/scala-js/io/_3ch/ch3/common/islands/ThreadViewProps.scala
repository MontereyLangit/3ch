package io._3ch.ch3.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.required

import scala.scalajs.js

/**
  * スレッド画面のリンクの1件
  */
trait ThreadLinkProps extends js.Object {

  /** リンク先のURL */
  val href: String

  /** 表示名 */
  val label: String
}

/**
  * ThreadViewJsのprops
  */
trait ThreadViewProps extends js.Object {

  /** スレッドタイトル */
  val title: String

  /** スレッドのURL */
  val url: String

  /** 表示範囲のdat本文 */
  val dat: String

  /** 表示範囲の先頭レス番号 */
  val first: Int

  /** 末尾まで表示するかどうか */
  val follows: Boolean

  /** 表示範囲を切り替えるリンク */
  val links: js.Array[ThreadLinkProps]

  /** 投稿フォームのprops */
  val postingForm: PostingFormProps
}

/**
  * ThreadViewJsのpropsの検証
  */
object ThreadViewProps {

  /** リンク1件の検証規則 */
  private val link = JsKind.Obj(List("href", "label").map(required(_, JsKind.Str)))

  /** propsの項目 */
  val fields: List[JsField] = List(
    required("title", JsKind.Str),
    required("url", JsKind.Str),
    required("dat", JsKind.Str),
    required("first", JsKind.Int),
    required("follows", JsKind.Bool),
    required("links", JsKind.Arr(link)),
    required("postingForm", JsKind.Obj(PostingFormProps.fields))
  )

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, ThreadViewProps] = JsShape.validate(raw, fields)
}
