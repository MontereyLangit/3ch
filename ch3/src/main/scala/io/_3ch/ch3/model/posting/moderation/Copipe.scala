package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.common.util.Md5

import scala.scalajs.js

/**
  * CoPiPeで照合する本文
  *
  * 畳み込みレベルが違う値同士は比べない
  *
  * @param level 畳み込みレベル（BBS_COPIPE）
  * @param hash 畳み込んだ本文のMD5
  */
final case class CopipeKey(level: Int, hash: String)

/**
  * CoPiPe（自他を問わない、同じ本文の書き込みの規制）
  *
  * 仕様は docs/post-rate-limit.md
  */
object Copipe {

  /** BBS_COPIPEが無いときの畳み込みレベル */
  val DefaultLevel: Int = 3

  private val MaxLevel = 5

  /** 直近として扱う期間（ミリ秒） */
  private val RecentMillis = 3600000L

  /** 最新の件数で対象になった書き込みを、対象から外すまでの期間（ミリ秒） */
  private val LifetimeMillis = 86400000L

  private val Url = """(?:h?ttps?://|www\.)[0-9A-Za-z!#$%&'()*+,\-./:;=?@_~]+""".r
  private val Reference = """(?:&gt;|＞){1,2}[0-9０-９][0-9０-９,\-]*""".r
  private val Blank = """(?:<br>|[\s　])+""".r
  private val CharacterReference = """&#?[0-9A-Za-z]+;""".r
  private val Number = "[0-9]+".r

  /**
    * BBS_COPIPEから畳み込みレベルを読み取ります
    *
    * 「3/86400」のように / が付いていれば、前の数だけを使う
    * 空と、0〜5以外の値では判定しない
    *
    * @param value BBS_COPIPEの値
    * @return 畳み込みレベル（判定しない場合はNone）
    */
  def level(value: Option[String]): Option[Int] = value.fold(Option(DefaultLevel)) { text =>
    text.takeWhile(_ != '/').trim.toIntOption.filter(number => number >= 0 && number <= MaxLevel)
  }

  /**
    * 照合する本文を作ります
    *
    * 畳み込むと何も残らない本文は、畳み込まずに比べる
    *
    * @param level 畳み込みレベル
    * @param message 本文（HTMLエスケープ済み、改行は br タグ）
    * @return 照合する本文
    */
  def key(level: Int, message: String): CopipeKey = {
    val folded = fold(level, message)
    CopipeKey(level, Md5.hex(if (folded.isEmpty) message else folded))
  }

  /**
    * 本文を畳み込みます
    *
    * 0は何もせず、レベルを上げるほど細かい違いを無視する
    *
    * @param level 畳み込みレベル
    * @param message 本文
    * @return 畳み込んだ本文
    */
  def fold(level: Int, message: String): String = {
    val steps: Seq[(Int, String => String)] = Seq(
      5 -> (_.split("<br>").map(_.trim).distinct.mkString("<br>")),
      2 -> (Url.replaceAllIn(_, "URL")),
      3 -> (Reference.replaceAllIn(_, "＞")),
      2 -> (Blank.replaceAllIn(_, "")),
      4 -> (text => compatible(CharacterReference.replaceAllIn(text, "")).toLowerCase),
      4 -> (Number.replaceAllIn(_, "0")),
      4 -> (rewrite(_)(c => Option.when(Character.isLetterOrDigit(c))(c))),
      5 -> (rewrite(_)(c => Option.when(c != '0')(hiragana(c)))),
      4 -> (squeeze(_, _ => true)),
      3 -> (squeeze(_, c => c > 0x7f && !isKanji(c))),
      1 -> (squeeze(_, _ <= 0x7f))
    )
    steps.collect { case (minimum, step) if level >= minimum => step }.foldLeft(message)((text, step) => step(text))
  }

  /**
    * 同じ本文を書けるようになるまでの秒数を返します
    *
    * 直近3600秒の書き込みは3600秒、最新の件数で対象になったそれより古い書き込みは1日から、経過した時間を引く
    *
    * @param last 同じ本文の最後の書き込み時刻（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return 残り秒数
    */
  def waitSeconds(last: Long, now: Long): Int = {
    val elapsed = (now - last).max(0L)
    val period = if (elapsed < RecentMillis) RecentMillis else LifetimeMillis
    ((period - elapsed + 999L) / 1000L).max(1L).toInt
  }

  /** 全角と半角などの違いをなくす */
  private def compatible(text: String): String =
    text.asInstanceOf[JsText].normalize("NFKC")

  /** JavaScriptの文字列のメソッド */
  @js.native
  private trait JsText extends js.Any {
    def normalize(form: String): String = js.native
  }

  private def codePoints(text: String): Vector[Int] =
    Vector.unfold(0)(at => Option.when(at < text.length)(text.codePointAt(at)).map(c => (c, at + Character.charCount(c))))

  private def rewrite(text: String)(convert: Int => Option[Int]): String =
    codePoints(text).flatMap(convert(_)).map(Character.toChars(_).mkString).mkString

  /** 対象の文字が続いていれば1文字にする */
  private def squeeze(text: String, target: Int => Boolean): String = {
    val points = codePoints(text)
    points.zip(-1 +: points).collect { case (c, previous) if c != previous || !target(c) => Character.toChars(c).mkString }.mkString
  }

  private def isKanji(c: Int): Boolean =
    c == '々' || c >= 0x3400 && c <= 0x9fff || c >= 0xf900 && c <= 0xfaff || c >= 0x20000 && c <= 0x3ffff

  private def hiragana(c: Int): Int = if (c >= 'ァ' && c <= 'ヶ') c - 0x60 else c
}
