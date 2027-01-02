package io._3ch.ch3.common.model.posting

import io._3ch.ch3.common.model.BbsSettings

/**
  * >>1の末尾に足す、スレ設定の変更内容と追記
  *
  * 専ブラも表示できるように、区切り線の後に書く。設定の変更内容はfontタグの赤文字にする
  * 投稿された本文の < はエスケープ済みなので、最初の区切り線から後だけが足した内容になる
  */
object SettingNote {

  /** 本文と足した内容の区切り */
  private val Separator = "<hr>"

  /**
    * >>1の末尾に足す文字列を作ります
    *
    * 変わった設定ごとに1行とし、変更後の値を書く
    * 区切り線は最初の変更の前にだけ入れる
    *
    * @param before 変更前のスレ設定
    * @param after 変更後のスレ設定
    * @param number コマンドを書いたレス番号
    * @param first >>1の現在の本文
    * @return 本文に続ける文字列（変更が無ければ空）
    */
  def append(before: BbsSettings, after: BbsSettings, number: Int, first: String): String = {
    val lines = after.value.collect {
      case (name, value) if !before.get(name).contains(value) => s"※設定変更 &gt;&gt;$number $name=$value"
    }
    if (lines.isEmpty) "" else lines.mkString(lead(first) + "<font color=\"red\">", " <br> ", "</font>")
  }

  /**
    * !add で>>1の末尾に足す文字列を作ります
    *
    * @param text 足す文（整形済み）
    * @param number コマンドを書いたレス番号
    * @param first >>1の現在の本文
    * @return 本文に続ける文字列
    */
  def add(text: String, number: Int, first: String): String = s"${lead(first)}※追記 &gt;&gt;$number <br> $text"

  /** 区切り線は最初に足すときだけ入れる */
  private def lead(first: String): String = if (first.contains(Separator)) " <br> " else Separator

  /**
    * >>1の本文を、投稿された本文と足した内容に分けます
    *
    * @param message datの本文
    * @return 投稿された本文と、区切り線から後の足した内容（無ければ空文字列）
    */
  def split(message: String): (String, String) = {
    val index = message.indexOf(Separator)
    if (index < 0) (message, "") else message.splitAt(index)
  }
}
