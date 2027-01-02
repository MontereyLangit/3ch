package io._3ch.bbsclient.model.thread

import io._3ch.bbsclient.model.thread.ThreadRows.Row

/**
  * フィードのスレに出すレス
  *
  * @param first 先頭のレス
  * @param omitted 先頭のレスの後に省略したレスの件数
  * @param head 続けて出すレス
  * @param folded 折りたたむレス
  * @param tail 折りたたんだレスの後に出す最新のレス
  */
private[bbsclient] final case class UnreadPosts(
    first: Option[Row],
    omitted: Int,
    head: Vector[Row],
    folded: Vector[Row],
    tail: Vector[Row]
)

/**
  * フィードのスレに出すレスの選び方
  */
private[bbsclient] object UnreadPosts {

  /**
    * 先頭のレスと、未読のレスを含む最新のレスを選びます
    *
    * 未読のレスは最初と最後のcount件ずつを出し、間を折りたたむ
    * 未読のレスがcount件より少なければ、既読のレスも含めて最新のcount件を出す
    *
    * @param rows スレのレス
    * @param count 1スレに出す最新レスの件数（BBS_CONTENTS_NUMBER）
    * @param seen 前に読んだときの最後のレス番号（未読をまとめて出さない場合はNone）
    * @param earlier さかのぼって出す件数
    * @return 出すレスと折りたたむレス
    */
  def select(rows: Vector[Row], count: Int, seen: Option[Int], earlier: Int): UnreadPosts = {
    val rest = rows.drop(1)
    val unread = seen.fold(0)(last => rest.count(_.number > last))
    val shown = rest.takeRight(math.max(count, unread) + earlier)
    val hidden = math.max(0, unread - count * 2)
    val (head, tail) = shown.splitAt(shown.size - (if (hidden > 0) count + hidden else 0))
    UnreadPosts(
      rows.headOption,
      rest.size - shown.size,
      head,
      if (hidden > 0) tail.take(hidden) else Vector.empty,
      if (hidden > 0) tail.drop(hidden) else Vector.empty
    )
  }
}
