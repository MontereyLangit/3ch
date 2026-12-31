package io._3ch.bbs.service.posting

import io._3ch.bbs.model.posting.{FormSanitizer, PostingError}
import io._3ch.bbs.external.web.TextDecoder
import io._3ch.bbs.util.SjisEncoding
import io._3ch.common.model.posting.PostForm

import scala.annotation.tailrec
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.typedarray.Uint8Array

/**
  * bbs.cgi のフォーム本文の復号
  *
  * submit が「書」で始まれば UTF-8、それ以外は専用ブラウザの Shift_JIS とみなす
  */
object PostingFormDecoder {

  /** submit の値を取り出す正規表現 */
  private val Submit = new js.RegExp("submit=([^&]+)")

  /** パーセント符号化の 16 進 2 桁に一致する正規表現 */
  private val HexByte = new js.RegExp("^[0-9a-fA-F]{2}$")

  /**
    * フォーム本文を復号し、投稿フォームに変換します
    *
    * submit がない本文と、専用ブラウザ以外からの Shift_JIS は、復号前に拒否
    * 使えない数値文字参照を含む投稿は、整形済みのフォームを添えて拒否
    *
    * @param body リクエスト本文のバイト列
    * @param isMonazilla 専用ブラウザからの投稿かどうか
    * @return 整形済みの投稿フォーム（拒否時は理由と、その時点のフォーム）
    * @throws js.JavaScriptException UTF-8 の本文のパーセント符号化が不正な場合
    */
  def decode(body: Uint8Array, isMonazilla: Boolean): Either[(PostingError, PostForm), PostForm] =
    decodeSubmission(body, isMonazilla).map(_._1)

  /**
    * フォーム本文を復号し、投稿フォームと確認署名に変換します
    *
    * 拒否の条件は decode と同じ
    * 確認署名（_confirm）は投稿フォームに含めない
    *
    * @param body リクエスト本文のバイト列
    * @param isMonazilla 専用ブラウザからの投稿かどうか
    * @return 整形済みの投稿フォームと確認署名（拒否時は理由と、その時点のフォーム）
    * @throws js.JavaScriptException UTF-8 の本文のパーセント符号化が不正な場合
    */
  def decodeSubmission(body: Uint8Array, isMonazilla: Boolean): Either[(PostingError, PostForm), (PostForm, String)] = {
    val text = new TextDecoder("utf-8").decode(body)
    val empty = PostForm(isMonazilla = isMonazilla)
    val isSJIS = !text.toLowerCase.contains("submit=%e6%9b%b8")
    if (!Submit.test(text)) Left(PostingError.NoSubmit -> empty)
    else if (isSJIS && !isMonazilla) Left(PostingError.SjisFromWeb -> empty.copy(isSJIS = true))
    else {
      val fields = text.split("&", -1).foldLeft(Map.empty[String, String]) { (acc, pair) =>
        val parts = pair.split("=", -1)
        if (parts.length >= 2 && parts(0).nonEmpty) {
          val encoded = parts(1).replace("+", " ")
          val decoded = if (isSJIS) decodeSjis(encoded) else js.URIUtils.decodeURIComponent(encoded)
          acc.updated(parts(0), decoded)
        } else acc
      }
      val form = FormSanitizer.fromFields(fields, isSJIS, isMonazilla)
      FormSanitizer.forbiddenField(fields) match {
        case Some(field) => Left(PostingError.ForbiddenReference(field) -> form)
        case None        => Right((form, fields.getOrElse("_confirm", "")))
      }
    }
  }

  private def decodeSjis(s: String): String = {
    @tailrec
    def bytes(i: Int, acc: Vector[Short]): Vector[Short] =
      if (i >= s.length) acc
      else if (s(i) == '%' && i + 2 < s.length && HexByte.test(s.substring(i + 1, i + 3)))
        bytes(i + 3, acc :+ Integer.parseInt(s.substring(i + 1, i + 3), 16).toShort)
      else bytes(i + 1, acc :+ s(i).toShort)
    SjisEncoding.decode(new Uint8Array(bytes(0, Vector.empty).toJSArray))
  }
}
