package io._3ch.ch3.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.{optional, required}

import scala.scalajs.js

/**
  * FeedJsのprops
  */
trait FeedProps extends js.Object {

  /** 板ID */
  val bbs: String

  /** 板の表示名 */
  val title: String

  /** 板概要とローカルルール */
  val headText: String

  /** 看板画像のURL（ない板では未指定） */
  val titlePicture: js.UndefOr[String]

  /** subject.txtの本文 */
  val subjectText: String

  /** スレッド検索語 */
  val query: String

  /** スレッドの並び順 */
  val sort: String

  /** 選択中のタブ */
  val tab: String

  /** サーバーで描画した時刻（Unixミリ秒） */
  val now: Double

  /** 1スレッドに表示する最新レスの件数 */
  val postCount: Double

  /** 新規スレッド作成フォームのprops */
  val postingForm: PostingFormProps
}

/**
  * FeedJsのpropsの検証
  */
object FeedProps {

  /** propsの項目 */
  val fields: List[JsField] =
    List("bbs", "title", "headText", "subjectText", "query", "sort", "tab").map(required(_, JsKind.Str)) ++ List(
      optional("titlePicture", JsKind.Str),
      required("now", JsKind.Num),
      required("postCount", JsKind.Num),
      required("postingForm", JsKind.Obj(PostingFormProps.fields))
    )

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正な場合は理由）
    */
  def validate(raw: js.Any): Either[String, FeedProps] = JsShape.validate(raw, fields)
}
