package io._3ch.ch3.model.posting

/**
  * 保存済みの目次
  *
  * 1行目は最終更新時刻（UNIX秒）、2行目以降は1件ごとの項目
  *
  * @param text 本文
  * @param etag 読み込み時のETag
  */
final case class StoredIndex(text: String, etag: Option[String]) {
  private val lines = text.split("\n", -1).toVector

  /**
    * 最終更新時刻（UNIX秒）を返します
    *
    * @return 最終更新時刻（項目の行がない場合と数値でない場合はNone）
    */
  def updatedAt: Option[Long] = lines.headOption.filter(_ => lines.sizeIs > 1).flatMap(_.strip.takeWhile(_.isDigit).toLongOption)

  /**
    * 1件ごとの項目を返します
    *
    * @return &lt;&gt; で区切った項目
    */
  def rows: Vector[Vector[String]] = lines.drop(1).map(_.strip.split("<>", -1).toVector)
}

/** 過去ログ目次のファイル */
enum ArchiveIndexFile {

  /** key の上 4 桁ごとのスレ一覧 */
  case ThreadIndex(bbs: String, key: String)

  /** 板のスレ帯の一覧 */
  case BandList(bbs: String)
}
