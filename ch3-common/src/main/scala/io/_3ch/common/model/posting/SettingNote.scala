package io._3ch.common.model.posting

import io._3ch.common.model.BbsSettings

/**
  * >>1の末尾に足す、スレ設定の変更内容
  *
  * 専ブラも表示できるように、区切り線の後にfontタグの赤文字で書く
  * 投稿された本文の < はエスケープ済みなので、最初の区切り線から後だけが変更内容になる
  */
object SettingNote {

  /** 本文と変更内容の区切り */
  private val Separator = "<hr>"

  /** 変更内容を囲むタグと区切り */
  private val Tags = "<hr>|</?font[^>]*>"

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
    val lead = if (first.contains(Separator)) " <br> " else Separator
    if (lines.isEmpty) "" else lines.mkString(lead + "<font color=\"red\">", " <br> ", "</font>")
  }

  /**
    * >>1の本文を、投稿された本文と変更内容に分けます
    *
    * @param message datの本文
    * @return 投稿された本文と、区切り線から後の変更内容（無ければ空文字列）
    */
  def split(message: String): (String, String) = {
    val index = message.indexOf(Separator)
    if (index < 0) (message, "") else message.splitAt(index)
  }

  /**
    * 変更内容から区切り線とfontタグを除きます
    *
    * @param note [[split]] で分けた変更内容
    * @return 改行をbrタグで表した文字列
    */
  def text(note: String): String = note.replaceAll(Tags, "")
}
