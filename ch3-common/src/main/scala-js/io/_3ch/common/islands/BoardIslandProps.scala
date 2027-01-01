package io._3ch.common.islands

import hx4s.props.{JsField, JsKind, JsShape}
import hx4s.props.JsShape.{optional, required}

import scala.scalajs.js

/**
  * スレ立てのコマンド補助の1件
  */
trait ThreadCommandProps extends js.Object {

  /** 挿入するコマンド */
  val text: String

  /** 表示名 */
  val label: String

  /** 挿入先の入力欄 */
  val field: String

  /** コマンドの説明 */
  val description: String
}

/**
  * PostingFormJsのprops
  */
trait PostingFormProps extends js.Object {

  /** 板ID */
  val bbs: String

  /** 投稿フォームのtime欄の値 */
  val time: String

  /** 画像アップロード用のImgurクライアントID */
  val imgurClientId: String

  /** 入力を補助するコマンドの一覧 */
  val commands: js.Array[ThreadCommandProps]

  /** 投稿先のスレッドキー（新規作成時は未指定） */
  val threadKey: js.UndefOr[String]

  /** 簡易表示フラグ */
  val compact: js.UndefOr[Boolean]
}

/**
  * PostingFormJsのpropsの検証
  */
object PostingFormProps {

  /** コマンド1件の検証規則 */
  private val command = JsKind.Obj(List("text", "label", "field", "description").map(required(_, JsKind.Str)))

  /** propsの項目 */
  val fields: List[JsField] = List(
    required("bbs", JsKind.Str),
    required("time", JsKind.Str),
    required("imgurClientId", JsKind.Str),
    required("commands", JsKind.Arr(command)),
    optional("threadKey", JsKind.Str),
    optional("compact", JsKind.Bool)
  )

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, PostingFormProps] = JsShape.validate(raw, fields)
}

/**
  * BoardDetailsJsのprops
  */
trait BoardDetailsProps extends js.Object {

  /** 板ID */
  val bbs: String

  /** 板概要とローカルルール */
  val headText: String

  /** 板設定 */
  val settingsText: String

  /** 投稿フォームのprops */
  val postingForm: PostingFormProps
}

/**
  * BoardDetailsJsのpropsの検証
  */
object BoardDetailsProps {

  /** propsの項目 */
  val fields: List[JsField] = List(
    required("bbs", JsKind.Str),
    required("headText", JsKind.Str),
    required("settingsText", JsKind.Str),
    required("postingForm", JsKind.Obj(PostingFormProps.fields))
  )

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, BoardDetailsProps] = JsShape.validate(raw, fields)
}

/**
  * ThreadListJsのprops
  */
trait ThreadListProps extends js.Object {

  /** 板ID */
  val bbs: String

  /** subject.txtの本文 */
  val subjectText: String

  /** スレッド検索語 */
  val query: String

  /** スレッドの並び順 */
  val sort: String

  /** サーバーで描画した時刻（Unixミリ秒） */
  val now: Double

  /** フィードの選択中のタブ */
  val feedTab: js.UndefOr[String]

  /** フィードで表示するレス数（一覧表示時は未指定） */
  val feedCount: js.UndefOr[Double]

  /** 画像アップロード用のImgurクライアントID */
  val imgurClientId: js.UndefOr[String]
}

/**
  * ThreadListJsのpropsの検証
  */
object ThreadListProps {

  /** propsの項目 */
  val fields: List[JsField] =
    List("bbs", "subjectText", "query", "sort").map(required(_, JsKind.Str)) ++ List(
      required("now", JsKind.Num),
      optional("feedTab", JsKind.Str),
      optional("feedCount", JsKind.Num),
      optional("imgurClientId", JsKind.Str)
    )

  /**
    * propsを検証します
    *
    * @param raw 検証する値
    * @return 検証済みのprops（不正なら理由）
    */
  def validate(raw: js.Any): Either[String, ThreadListProps] = JsShape.validate(raw, fields)
}
