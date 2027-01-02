package io._3ch.ch3.common.model.federation

/**
  * メール欄の sage による「連合なし」の指定
  *
  * 空白（全角を含む）で区切った単語が sage と一致すれば指定とみなし、大文字と小文字は区別しない
  */
object FederationOptOut {
  private val Word = "sage"

  /**
    * 連合なしの指定があるかを判定します
    *
    * @param mail メール欄
    * @return 判定結果
    */
  def isRequested(mail: String): Boolean = words(mail).exists(isOptOut)

  /**
    * 連合なしの指定を切り替えたメール欄を返します
    *
    * ほかの単語は残し、半角の空白1つで区切り直す
    *
    * @param mail メール欄
    * @return 切り替えた後のメール欄
    */
  def toggle(mail: String): String =
    (if (isRequested(mail)) words(mail).filterNot(isOptOut) else words(mail) :+ Word).mkString(" ")

  private def words(mail: String): Vector[String] = mail.split("[\\s\u3000]+").toVector.filter(_.nonEmpty)

  private def isOptOut(word: String): Boolean = word.equalsIgnoreCase(Word)
}
