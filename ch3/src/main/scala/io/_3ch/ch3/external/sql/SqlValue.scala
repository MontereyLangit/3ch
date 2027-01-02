package io._3ch.ch3.external.sql

import scala.scalajs.js

/** 1列だけの結果の読み取り */
private[ch3] object SqlValue {

  /**
    * 行の先頭の列を読みます
    *
    * 値の形が合わなければ例外にする
    *
    * @param row 行
    * @param column 列の変換
    * @return 先頭の列の値
    */
  def first[A](row: js.Dictionary[js.Any])(using column: SqlColumn[A]): A =
    row.values.headOption.flatMap(column.decode).getOrElse(throw new IllegalStateException("結果の列を読めません"))
}
