package io._3ch.bbsclient.model.thread

/**
  * 表示しないレスの条件
  *
  * @param muted ミュートしたID
  * @param words NGワード
  */
private[bbsclient] final case class PostFilter(muted: Vector[String] = Vector.empty, words: Vector[String] = Vector.empty) {

  /**
    * レスを非表示にするか判定します
    *
    * @param row レス
    * @return IDをミュートしているか、名前・メール・ID・本文のどれかがNGワードを含むとき true
    */
  def hides(row: ThreadRows.Row): Boolean =
    muted.contains(row.id) ||
      (words.nonEmpty && {
        val text = row.text
        words.exists(text.contains)
      })
}

/**
  * 非表示条件の入力変換
  */
private[bbsclient] object PostFilter {

  /**
    * 空行と重複を除いた行を返します
    *
    * @param text 1行に1件の文字列
    * @return 各行
    */
  def lines(text: String): Vector[String] = text.linesIterator.map(_.trim).filter(_.nonEmpty).toVector.distinct
}
