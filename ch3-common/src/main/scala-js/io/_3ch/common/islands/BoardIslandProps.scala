package io._3ch.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.{optional, required}

import scala.scalajs.js

/** スレ立てのコマンド補助の 1 件 */
trait ThreadCommandProps extends js.Object {
  val text: String
  val label: String
  val field: String
  val description: String
}

/** PostingFormJs の props。threadKey が無ければ新規スレッド作成のフォーム */
trait PostingFormProps extends js.Object {
  val bbs: String
  val time: String
  val imgurClientId: String
  val commands: js.Array[ThreadCommandProps]
  val threadKey: js.UndefOr[String]
  val compact: js.UndefOr[Boolean]
}

object PostingFormProps {
  private val command = JsKind.Obj(List("text", "label", "field", "description").map(required(_, JsKind.Str)))
  val fields: List[JsField] = List(
    required("bbs", JsKind.Str),
    required("time", JsKind.Str),
    required("imgurClientId", JsKind.Str),
    required("commands", JsKind.Arr(command)),
    optional("threadKey", JsKind.Str),
    optional("compact", JsKind.Bool)
  )
  def validate(raw: js.Any): Either[String, PostingFormProps] = JsShape.validate(raw, fields)
}

/** BoardDetailsJs の props。新規スレッド作成のフォームの props は postingForm に入れ子で持つ */
trait BoardDetailsProps extends js.Object {
  val bbs: String
  val headText: String
  val settingsText: String
  val postingForm: PostingFormProps
}

object BoardDetailsProps {
  val fields: List[JsField] = List(
    required("bbs", JsKind.Str),
    required("headText", JsKind.Str),
    required("settingsText", JsKind.Str),
    required("postingForm", JsKind.Obj(PostingFormProps.fields))
  )
  def validate(raw: js.Any): Either[String, BoardDetailsProps] = JsShape.validate(raw, fields)
}

/** ThreadListJs の props。subjectText は subject.txt の本文、now はサーバーで描画したときのミリ秒 */
trait ThreadListProps extends js.Object {
  val bbs: String
  val subjectText: String
  val query: String
  val sort: String
  val now: Double
  val feedTab: js.UndefOr[String]
  val feedCount: js.UndefOr[Double]
  val imgurClientId: js.UndefOr[String]
}

object ThreadListProps {
  val fields: List[JsField] =
    List("bbs", "subjectText", "query", "sort").map(required(_, JsKind.Str)) ++ List(
      required("now", JsKind.Num),
      optional("feedTab", JsKind.Str),
      optional("feedCount", JsKind.Num),
      optional("imgurClientId", JsKind.Str)
    )
  def validate(raw: js.Any): Either[String, ThreadListProps] = JsShape.validate(raw, fields)
}
