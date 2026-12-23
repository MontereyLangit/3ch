package io._3ch.bbs.domain.posting

import io._3ch.common.domain.posting.{CharReferences, PostForm}

import scala.scalajs.js
import scala.scalajs.js.JSStringOps.*

/** 復号済みのフォーム値を整形し、名前欄のコマンドを読む */
object FormSanitizer {
  private val Trip = new js.RegExp("^([^#]*?)(?<!&#[xX]?[0-9a-fA-F]{1,8});?#(.+)$")
  private val Replacements: Seq[(js.RegExp, String)] = Seq(
    s"&(?!${CharReferences.Syntax})" -> "&amp;",
    "\"" -> "&quot;",
    "<" -> "&lt;",
    ">" -> "&gt;",
    "'" -> "&apos;",
    "\t" -> " ",
    // 改行の参照を実際の改行に戻してから <br> にする。CR と LF の組は、参照と混ざっていても 1 つになる
    "&#(?:0*10|[xX]0*[aA]);" -> "\n",
    "&#(?:0*13|[xX]0*[dD]);" -> "\r",
    "\r\n?|\n" -> "<br>",
    "[\\x00-\\x1F\\x7F-\\x9F\\u2028\\u2029]" -> ""
  ).map((pattern, replacement) => new js.RegExp(pattern, "g") -> replacement)

  /**
    * 復号済みで整形前のフォーム値のうち、使えない数値文字参照がある最初の欄。題名、名前、本文の順に調べる。
    * 返信（key に数字がある）の題名は PostRouting が捨てるので調べない
    */
  def forbiddenField(values: Map[String, String]): Option[PostField] = {
    def value(name: String): String = values.getOrElse(name, "")
    val creating = !value("key").exists(c => c >= '0' && c <= '9')
    if (creating && CharReferences.hasForbidden(value("subject"))) Some(PostField.Subject)
    else if (CharReferences.hasForbidden(value("FROM")) || CharReferences.hasNameMark(value("FROM"))) Some(PostField.Name)
    else if (CharReferences.hasForbidden(value("MESSAGE"))) Some(PostField.Message)
    else None
  }

  /** HTML 用にエスケープする。名前欄は # 以降を捨て、!id と !no を読む */
  def fromFields(values: Map[String, String], isSJIS: Boolean = false, isMonazilla: Boolean = false): PostForm = {
    val fields = values.map { case (name, value) => name -> sanitize(value) }
    def field(name: String): String = fields.getOrElse(name, "")
    val form = PostForm(
      name = field("FROM").replace("★", "☆").replace("◆", "◇").replace("＃", "#"),
      mail = field("mail").replace("＃", "#"),
      message = field("MESSAGE"),
      subject = field("subject"),
      bbs = field("bbs"),
      key = field("key"),
      time = field("time"),
      submit = field("submit"),
      isSJIS = isSJIS,
      isMonazilla = isMonazilla
    )
    val trip = Trip.exec(form.name)
    val commands = NameCommands.parse(if (trip == null) form.name else trip(1).get)
    form.copy(name = commands.name, showId = commands.showId || field("showid").nonEmpty, noNusi = commands.noNusi)
  }

  /** HTML の特殊文字、改行、制御文字を置き換える。改行以外の、正しい形の数値文字参照は残す */
  def sanitize(value: String): String =
    Replacements.foldLeft(value) { case (text, (pattern, replacement)) => text.jsReplace(pattern, replacement) }
}
