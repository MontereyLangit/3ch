package io._3ch.ch3.common.model.posting

/**
  * datの行と投稿者情報の行の書式
  */
object DatLineFormatter {

  /**
    * 本文の最初の <br> の前後に空白を入れます
    *
    * 2つ目以降の <br> は変えない
    *
    * @param message 本文
    * @return 空白を入れた本文
    */
  def spaceFirstBreak(message: String): String = {
    val index = message.indexOf("<br>")
    if (index < 0) message else message.take(index) + " <br> " + message.drop(index + 4)
  }

  /**
    * datの1行を返します
    *
    * 書式は 名前<>メール<>日付<> 本文 <>スレッドタイトル
    *
    * @param name 名前欄
    * @param mail メール欄
    * @param date 日付欄
    * @param message 本文
    * @param title スレッドタイトル（返信は空文字列）
    * @return dat1行分（改行は含まない）
    */
  def datLine(name: String, mail: String, date: String, message: String, title: String): String =
    s"$name<>$mail<>$date<> $message <>$title"

  /**
    * 投稿者情報の1行を返します
    *
    * 書式は レス番号<>投稿者情報
    *
    * @param number レス番号
    * @param userInfo 投稿者情報
    * @return 投稿者情報1行分（改行は含まない）
    */
  def logLine(number: Int, userInfo: String): String = s"$number<>$userInfo"
}
