package io._3ch.ch3.common.model

/**
  * read.cgi で表示するレスの範囲
  *
  * @param follows 末尾までの表示かどうか
  * @param bounds レスの総数から、表示する範囲の始め（0から、含む）と終わり（含まない）を求める関数
  */
final case class ThreadSelection(follows: Boolean, bounds: Int => (Int, Int))

/**
  * read.cgi のパスによるレスの範囲の指定
  */
object ThreadSelection {

  /** 末尾から件数を指定する範囲（l50 など） */
  private val Latest = "l([1-9][0-9]{0,8})".r

  /** レス番号1件の指定 */
  private val Single = "([1-9][0-9]{0,8})".r

  /** 開始と終了の番号の指定（終了は省略可） */
  private val Interval = "([1-9][0-9]{0,8})-([1-9][0-9]{0,8})?".r

  /**
    * 範囲の指定を読み取ります
    *
    * 空なら全レス
    *
    * @param text パスのうち範囲を指定する部分（l50、12、1-100、101- など）
    * @return 表示する範囲（形式が不正ならNone）
    */
  def parse(text: String): Option[ThreadSelection] = text match {
    case ""                   => Some(ThreadSelection(follows = true, size => (0, size)))
    case Latest(count)        => Some(ThreadSelection(follows = true, size => (math.max(0, size - count.toInt), size)))
    case Single(n)            => Some(ThreadSelection(follows = false, _ => (n.toInt - 1, n.toInt)))
    case Interval(from, null) => Some(ThreadSelection(follows = true, size => (from.toInt - 1, size)))
    case Interval(from, to) if from.toInt <= to.toInt => Some(ThreadSelection(follows = false, _ => (from.toInt - 1, to.toInt)))
    case _                                            => None
  }
}
