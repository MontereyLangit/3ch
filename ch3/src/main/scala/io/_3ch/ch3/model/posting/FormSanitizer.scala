package io._3ch.ch3.model.posting

import io._3ch.ch3.common.model.posting.{CharReferences, PostForm}

import scala.scalajs.js
import scala.scalajs.js.JSStringOps.*

/** 投稿フォームの整形と検査 */
object FormSanitizer {

  /** 名前欄の # 以降（旧トリップキー）を切り分ける正規表現 */
  private val Trip = new js.RegExp("^([^#]*?)(?<!&#[xX]?[0-9a-fA-F]{1,8});?#(.+)$")

  /** 上から順に適用する、整形の置換規則 */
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
   * 使えない数値文字参照がある最初の欄を探します
   *
   * 題名、名前、本文の順に検査
   * 名前だけは ★ と ◆ の参照も対象
   * 返信（key に数字がある）の題名は PostRouting が捨てるため対象外
   *
   * @param values 復号済みで整形前のフォーム値（キーは項目名）
   * @return 該当する欄（なければ None）
   */
  def forbiddenField(values: Map[String, String]): Option[PostField] = {
    def value(name: String): String = values.getOrElse(name, "")
    val creating = !value("key").exists(c => c >= '0' && c <= '9')
    if (creating && CharReferences.hasForbidden(value("subject"))) Some(PostField.Subject)
    else if (CharReferences.hasForbidden(value("FROM")) || CharReferences.hasNameMark(value("FROM"))) Some(PostField.Name)
    else if (CharReferences.hasForbidden(value("MESSAGE"))) Some(PostField.Message)
    else None
  }

  /**
   * フォーム値を整形し、投稿フォームを組み立てます
   *
   * 名前欄の ★ は ☆、◆ は ◇ に置換し、# 以降は破棄
   * 名前欄の !id と !no はコマンドとして読み取り、名前から除去
   *
   * @param values 復号済みで整形前のフォーム値（キーは項目名）
   * @param isSJIS Shift_JIS で送られた投稿かどうか
   * @param isMonazilla 専用ブラウザからの投稿かどうか
   * @return 整形済みの投稿フォーム
   */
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

  /**
   * 文字列を dat と HTML に埋め込める形に整形します
   *
   * HTML の特殊文字はエスケープ、改行は <br>、タブは空白に置換
   * その他の制御文字と U+2028・U+2029 は除去
   * 正しい形の数値文字参照は、改行を指すものだけ <br> に置き換え、残りはそのまま残す
   *
   * @param value 復号済みの文字列
   * @return 整形後の文字列
   */
  def sanitize(value: String): String =
    Replacements.foldLeft(value) { case (text, (pattern, replacement)) => text.jsReplace(pattern, replacement) }
}
