package io._3ch.bbsclient.model.thread

import io._3ch.bbsclient.model.thread.ThreadRows.Row

/**
  * フィードのスレに出すレス
  *
  * @param first 先頭のレス
  * @param omitted 先頭のレスの後に省略したレスの件数
  * @param read 先頭のレスに続けて出す既読のレス
  * @param unread 既読のレスに続けて出す未読のレス（未読を分けて出さない場合は空）
  * @param folded 折りたたむ未読のレス
  * @param tail 折りたたんだレスの後に出す最新のレス
  */
private[bbsclient] final case class UnreadPosts(
    first: Option[Row],
    omitted: Int,
    read: Vector[Row],
    unread: Vector[Row],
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
    * 未読のレスの前には、既読の最後の1件と、最新のcount件に足りない分の既読のレスを出す
    *
    * @param rows スレのレス
    * @param count 1スレに出す最新レスの件数（BBS_CONTENTS_NUMBER）
    * @param seen 前に読んだときの最後のレス番号（未読を分けて出さない場合はNone）
    * @param earlier さかのぼって出す件数
    * @return 出すレスと折りたたむレス
    */
  def select(rows: Vector[Row], count: Int, seen: Option[Int], earlier: Int): UnreadPosts = {
    val (old, unread) = rows.drop(1).partition(row => seen.forall(row.number <= _))
    val read = old.takeRight(math.max(count - unread.size, if (unread.isEmpty) 0 else 1) + earlier)
    val hidden = math.max(0, unread.size - count * 2)
    val (head, rest) = unread.splitAt(if (hidden > 0) count else unread.size)
    UnreadPosts(rows.headOption, old.size - read.size, read, head, rest.take(hidden), rest.drop(hidden))
  }
}
