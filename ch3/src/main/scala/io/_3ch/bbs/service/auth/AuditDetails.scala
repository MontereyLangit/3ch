package io._3ch.bbs.service.auth

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 監査ログの詳細の変換
  */
private[auth] object AuditDetails {

  /**
    * 詳細をJSONにします
    *
    * 項目名の順に並べ、空ならNone
    *
    * @param details 項目名と値（認証情報を含めないこと）
    * @return JSON
    */
  def toJson(details: Map[String, String]): Option[String] =
    Option.when(details.nonEmpty)(js.JSON.stringify(js.Dictionary(details.toSeq.sorted*)))

  /**
    * 項目の並びをJSONの配列にします
    *
    * @param rows 項目名と値の組の並び
    * @return JSON
    */
  def toJsonArray(rows: Seq[Seq[(String, String)]]): String = js.JSON.stringify(rows.map(row => js.Dictionary(row*)).toJSArray)
}
