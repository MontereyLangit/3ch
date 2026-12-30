package io._3ch.bbs.repository.sql

import scala.scalajs.js

/** 1列だけの結果の読み取り */
private[sql] object SqlValue {

  /** 行の先頭の列を読む。値の形が合わなければ例外にする */
  def first[A](row: js.Dictionary[js.Any])(using column: SqlColumn[A]): A =
    row.values.headOption.flatMap(column.decode).getOrElse(throw new IllegalStateException("結果の列を読めません"))
}
