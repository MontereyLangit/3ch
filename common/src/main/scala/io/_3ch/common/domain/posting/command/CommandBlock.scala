package io._3ch.common.domain.posting.command

/** 本文の先頭で読んだコマンドの 1 語 */
enum CommandDirective {

  /** !SETTING:KEY=VALUE、または互換の !SETTING:KEY:VALUE。key と value は書かれたままで、まだ検証していない */
  case Setting(key: String, value: String)

  /** !SETTING: で始まるが、KEY と区切りが読めない語 */
  case Malformed
}

/** 本文の先頭にあるコマンドの列。引用や本文の途中にあるコマンドは読まない */
object CommandBlock {

  /** 1 つの投稿に書けるコマンドの数の上限 */
  val MaxDirectives: Int = 10

  private val Prefix = "!SETTING:"
  private val Break = "<br>"

  /**
    * 本文の先頭からコマンドの語を読む。語の区切りは半角空白か <br> の 1 つ以上で、先頭に空白は置けない。
    * コマンドではない語が出たら読むのをやめる。上限を超えたことが分かるように、MaxDirectives + 1 語まで読む
    */
  def parse(message: String): List[CommandDirective] = {
    @annotation.tailrec
    def read(rest: String, parsed: List[CommandDirective]): List[CommandDirective] =
      if (parsed.lengthIs > MaxDirectives || !rest.startsWith(Prefix)) parsed.reverse
      else {
        val word = rest.take(wordLength(rest))
        read(skipSeparators(rest.drop(word.length)), directive(word.drop(Prefix.length)) :: parsed)
      }
    read(message, Nil)
  }

  private def wordLength(text: String): Int =
    List(text.indexOf(' '), text.indexOf(Break)).filter(_ >= 0).minOption.getOrElse(text.length)

  @annotation.tailrec
  private def skipSeparators(text: String): String =
    if (text.startsWith(" ")) skipSeparators(text.drop(1))
    else if (text.startsWith(Break)) skipSeparators(text.drop(Break.length))
    else text

  private def directive(body: String): CommandDirective = {
    val (key, rest) = body.span(c => (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_')
    if (key.nonEmpty && (rest.startsWith("=") || rest.startsWith(":"))) CommandDirective.Setting(key, rest.drop(1))
    else CommandDirective.Malformed
  }
}
