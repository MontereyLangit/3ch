package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.bbs.external.cloudflare.WorkerEnv

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 過去ログ目次とheadline.txtのリポジトリ
  *
  * R2に置く
  */
object ArchiveIndexRepository {
  private val headlineFile = "headline.txt"

  /**
    * 過去ログ目次を取得します
    *
    * @param env Workersの実行環境
    * @param file 対象の目次ファイル
    * @return 目次の本文とETag
    */
  def find(env: WorkerEnv)(file: ArchiveIndexFile): Future[Option[StoredIndex]] = read(env, path(file))

  /**
    * 過去ログ目次を条件付きで書き込みます
    *
    * 空でないETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合と空の場合は、doesNotExistを条件に指定
    *
    * @param env Workersの実行環境
    * @param file 対象の目次ファイル
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    * @return 書き込めたかどうか
    */
  def save(env: WorkerEnv)(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] = {
    val condition = etag.filter(_.nonEmpty).fold(js.Dynamic.literal(doesNotExist = true))(t => js.Dynamic.literal(etagMatches = t))
    put(env, path(file), value, condition).map(result =>
      result != null && js.Dynamic.global.Boolean(result.uploaded).asInstanceOf[Boolean]
    )
  }

  /**
    * headline.txtを取得します
    *
    * @param env Workersの実行環境
    * @return headline.txtの本文とETag
    */
  def findHeadline(env: WorkerEnv)(): Future[Option[StoredIndex]] = read(env, headlineFile)

  /**
    * headline.txtを条件付きで書き込みます
    *
    * ETagがある場合は、保存済みのETagと一致するときだけ書き込む
    * ETagがない場合は条件なしで書き込む
    * 条件に合わず書き込めなかった場合も正常終了
    *
    * @param env Workersの実行環境
    * @param value 書き込む本文
    * @param etag 読み込み時のETag
    */
  def saveHeadline(env: WorkerEnv)(value: String, etag: Option[String]): Future[Unit] =
    put(env, headlineFile, value, js.Dynamic.literal(etagMatches = etag.orUndefined)).map(_ => ())

  private def path(file: ArchiveIndexFile): String = file match {
    case ArchiveIndexFile.ThreadIndex(bbs, key) => s"$bbs/thread/${key.take(4)}/subject.txt"
    case ArchiveIndexFile.BandList(bbs)         => s"$bbs/thread/subject.txt"
  }

  private def read(env: WorkerEnv, file: String): Future[Option[StoredIndex]] = env.ch3www.get(file).toFuture.flatMap { obj =>
    if (obj == null) Future.successful(None)
    else {
      val etag = obj.asInstanceOf[js.Dynamic].etag.asInstanceOf[js.Any]
      obj.text().toFuture.map(text => Some(StoredIndex(text, if (etag == null || js.isUndefined(etag)) None else Some(etag.toString))))
    }
  }

  private def put(env: WorkerEnv, file: String, value: String, condition: js.Dynamic): Future[js.Dynamic] =
    env.ch3www.asInstanceOf[js.Dynamic].put(file, value, js.Dynamic.literal(onlyIf = condition))
      .asInstanceOf[js.Promise[js.Dynamic]].toFuture
}
