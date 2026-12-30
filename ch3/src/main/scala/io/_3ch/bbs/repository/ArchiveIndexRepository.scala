package io._3ch.bbs.repository

import io._3ch.bbs.domain.posting.{StoredIndex, ArchiveIndexFile}
import io._3ch.bbs.service.posting.ports.ArchiveIndexStore
import io._3ch.bbs.external.cloudflare.WorkerEnv

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 過去ログ目次リポジトリ
  */
object ArchiveIndexRepository {

  /** headline.txtのR2オブジェクトキー */
  val HeadlineFile = "headline.txt"

  /**
    * unixtime上位4桁別の過去ログ目次のオブジェクトキーを生成します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return R2のオブジェクトキー
    */
  def subjectFile(board: String, key: String): String = s"$board/thread/${key.take(4)}/subject.txt"

  /**
    * 板のunixtime上位4桁一覧のオブジェクトキーを生成します
    *
    * @param board 板ID
    * @return R2のオブジェクトキー
    */
  def archiveListFile(board: String): String = s"$board/thread/subject.txt"

  /**
    * R2から本文とETagを取得します
    *
    * @param file R2のオブジェクトキー
    * @param e Workersの実行環境
    * @return 本文とETag
    */
  def read(file: String, e: WorkerEnv): Future[Option[StoredIndex]] =
    e.ch3www.get(file).toFuture.flatMap { obj =>
      if (obj == null) Future.successful(None)
      else {
        val etag = obj.asInstanceOf[js.Dynamic].etag.asInstanceOf[js.Any]
        obj.text().toFuture.map(text => Some(StoredIndex(text, if (etag == null || js.isUndefined(etag)) None else Some(etag.toString))))
      }
    }

  /**
    * 過去ログ目次を条件付きで書き込みます
    *
    * 空でないETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合と空の場合は、doesNotExistを条件に指定
    *
    * @param file R2のオブジェクトキー
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    * @param e Workersの実行環境
    * @return 書き込めたかどうか
    */
  def writeIndex(file: String, value: String, etag: Option[String], e: WorkerEnv): Future[Boolean] = {
    val condition = etag.filter(_.nonEmpty).fold(js.Dynamic.literal(doesNotExist = true))(t => js.Dynamic.literal(etagMatches = t))
    put(file, value, condition, e).map(result => result != null && js.Dynamic.global.Boolean(result.uploaded).asInstanceOf[Boolean])
  }

  /**
    * headline.txtを条件付きで書き込みます
    *
    * ETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合は条件なしで書き込む
    * 条件に合わず書き込めなかった場合も正常終了
    *
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    * @param e Workersの実行環境
    * @return 書き込み処理の完了
    */
  def writeHeadline(value: String, etag: Option[String], e: WorkerEnv): Future[Unit] =
    put(HeadlineFile, value, js.Dynamic.literal(etagMatches = etag.orUndefined), e).map(_ => ())

  private def put(file: String, value: String, condition: js.Dynamic, e: WorkerEnv): Future[js.Dynamic] =
    e.ch3www.asInstanceOf[js.Dynamic].put(file, value, js.Dynamic.literal(onlyIf = condition)).asInstanceOf[js.Promise[js.Dynamic]].toFuture

  /**
    * 投稿処理で使う過去ログ目次ストアを生成します
    *
    * @param e Workersの実行環境
    * @return 過去ログ目次ストア
    */
  def store(e: WorkerEnv): ArchiveIndexStore = new ArchiveIndexStore {
    private def path(file: ArchiveIndexFile): String = file match {
      case ArchiveIndexFile.ThreadIndex(bbs, key) => subjectFile(bbs, key)
      case ArchiveIndexFile.BandList(bbs)         => archiveListFile(bbs)
    }
    def read(file: ArchiveIndexFile): Future[Option[StoredIndex]] = ArchiveIndexRepository.read(path(file), e)
    def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] = writeIndex(path(file), value, etag, e)
    def readHeadline(): Future[Option[StoredIndex]] = ArchiveIndexRepository.read(HeadlineFile, e)
    def writeHeadline(value: String, etag: Option[String]): Future[Unit] = ArchiveIndexRepository.writeHeadline(value, etag, e)
  }
}
