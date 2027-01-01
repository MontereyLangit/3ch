package io._3ch.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.required

import scala.scalajs.js

/** スレッド画面のリンクの 1 件 */
trait ThreadLinkProps extends js.Object {
  val href: String
  val label: String
}

/** ThreadViewJs の props。dat は表示する範囲の行、first はその最初のレス番号、follows は末尾までの表示かどうか */
trait ThreadViewProps extends js.Object {
  val title: String
  val url: String
  val dat: String
  val first: Int
  val follows: Boolean
  val links: js.Array[ThreadLinkProps]
  val postingForm: PostingFormProps
}

object ThreadViewProps {
  private val link = JsKind.Obj(List("href", "label").map(required(_, JsKind.Str)))
  val fields: List[JsField] = List(
    required("title", JsKind.Str),
    required("url", JsKind.Str),
    required("dat", JsKind.Str),
    required("first", JsKind.Int),
    required("follows", JsKind.Bool),
    required("links", JsKind.Arr(link)),
    required("postingForm", JsKind.Obj(PostingFormProps.fields))
  )
  def validate(raw: js.Any): Either[String, ThreadViewProps] = JsShape.validate(raw, fields)
}
