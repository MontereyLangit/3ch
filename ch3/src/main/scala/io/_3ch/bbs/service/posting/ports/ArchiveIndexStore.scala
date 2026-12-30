package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.{StoredIndex, ArchiveIndexFile}
import scala.concurrent.Future

/**
  * 過去ログ目次ストア
  */
trait ArchiveIndexStore {

  /**
    * 過去ログ目次を取得します
    *
    * @param file 対象の目次ファイル
    * @return 目次の本文とETag
    */
  def read(file: ArchiveIndexFile): Future[Option[StoredIndex]]

  /**
    * 過去ログ目次を条件付きで書き込みます
    *
    * ETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合は、対象のファイルが存在しないときだけ書き込む
    *
    * @param file 対象の目次ファイル
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    * @return 書き込めたかどうか
    */
  def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean]

  /**
    * headline.txtを取得します
    *
    * @return headline.txtの本文とETag
    */
  def readHeadline(): Future[Option[StoredIndex]]

  /**
    * headline.txtを条件付きで書き込みます
    *
    * ETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合は条件なしで書き込む
    * 条件に合わず書き込めなかった場合も正常終了
    *
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    * @return 書き込み処理の完了
    */
  def writeHeadline(value: String, etag: Option[String]): Future[Unit]
}
