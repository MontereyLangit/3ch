package io._3ch.bbs.repository.sql

/**
  * 行の定義から組み立てるSQL
  */
object SqlText {

  /**
    * SELECTに並べる列名を返します
    *
    * @param alias 表の別名（空は付けない）
    * @return コンマ区切りの列名
    */
  def columns[A](alias: String = "")(using row: SqlRow[A]): String =
    row.columns.map(name => if (alias.isEmpty) name else s"$alias.$name").mkString(", ")

  /**
    * 1行を追加するINSERT文と値を返します
    *
    * @param table 表名
    * @param value 追加する行
    * @param extra 行の定義に無い列とその値
    * @param suffix ON CONFLICT などの続き
    * @return INSERT文と値
    */
  def insert[A](table: String, value: A, extra: Seq[(String, SqlParam)], suffix: String)(using
      row: SqlRow[A]
  ): (String, Vector[SqlParam]) = {
    val names = row.columns ++ extra.map(_._1)
    val places = names.indices.map(index => s"?${index + 1}").mkString(", ")
    (s"INSERT INTO $table(${names.mkString(", ")}) VALUES ($places) $suffix", row.params(value) ++ extra.map(_._2))
  }
}
