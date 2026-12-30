package io._3ch.bbs.repository

import io._3ch.bbs.domain.entity.{Post, PosterLog, ThreadMeta, ThreadPostCount, ThreadStatus}
import io._3ch.bbs.external.cloudflare.{ThreadV2DoStub, WorkerEnv}
import io._3ch.bbs.repository.sql.SqlRow
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.{BoardId, ThreadKey}
import io._3ch.common.domain.posting.ThreadWriteRejection

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * スレッドのレスと投稿者情報のリポジトリ
  *
  * @param board 板ID
  * @param key スレッドキー
  * @param env Workersの実行環境
  */
final class ThreadV2Repository(board: BoardId, key: ThreadKey, env: WorkerEnv) {

  /** Thread DOのスタブ */
  private val stub: ThreadV2DoStub = env.THREAD_DO.get(env.THREAD_DO.idFromName(s"${board.value}/${key.value}"))

  /**
    * レスと投稿者情報を追記します
    *
    * レス番号は渡した値によらず、追記の時点で決まる
    *
    * @param post レス
    * @param log 投稿者情報
    * @param creating スレ立てによる書き込みか
    * @return 確定したレス番号、または拒否の理由
    */
  def append(post: Post, log: PosterLog, creating: Boolean): Future[Either[ThreadWriteRejection, Int]] =
    stub.append(SqlRow[Post].encode(post), SqlRow[PosterLog].encode(log), creating).toFuture.map { result =>
      result.resNo.toOption.toRight(
        result.rejection.toOption.flatMap(ThreadWriteRejection.fromCode).getOrElse(ThreadWriteRejection.Unavailable)
      )
    }

  /** すべてのレスをレス番号順に取得します */
  def findPosts(): Future[Vector[Post]] = stub.getPosts().toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * 範囲のレスをレス番号順に取得します
    *
    * @param from 先頭のレス番号
    * @param to 末尾のレス番号
    * @return レス
    */
  def findPostsBetween(from: Int, to: Int): Future[Vector[Post]] =
    stub.getPostsBetween(from, to).toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * 最新のレスをレス番号順に取得します
    *
    * @param limit 件数
    * @return レス
    */
  def findLatestPosts(limit: Int): Future[Vector[Post]] = stub.getLatestPosts(limit).toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * レスの表示内容を差し替えます（あぼーん）
    *
    * @param post 差し替え後のレス
    * @return 差し替えたか
    */
  def replacePost(post: Post): Future[Boolean] = stub.replacePost(SqlRow[Post].encode(post)).toFuture

  /**
    * レスの投稿者情報を取得します
    *
    * @param resNo レス番号
    * @return 保存期限内の投稿者情報
    */
  def findPosterLog(resNo: Int): Future[Option[PosterLog]] =
    stub.getPosterLog(resNo).toFuture.map(_.toVector.map(SqlRow[PosterLog].decode).headOption)

  /**
    * アカウントまたはIPが同じ投稿者情報を取得します
    *
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return レス番号順の投稿者情報
    */
  def findPosterLogs(accountId: Option[String], ip: Option[String]): Future[Vector[PosterLog]] =
    stub.getPosterLogs(accountId.orUndefined, ip.orUndefined).toFuture.map(_.toVector.map(SqlRow[PosterLog].decode))

  /**
    * スレッド内の直近の書き込みを数えます
    *
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 対象にする件数（timecount）
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return 書き込み数
    */
  def countRecentPosts(since: Long, limit: Int, accountId: Option[String], ip: Option[String]): Future[ThreadPostCount] =
    stub.countRecentPosts(since.toDouble, limit, accountId.orUndefined, ip.orUndefined).toFuture.map(SqlRow[ThreadPostCount].decode)

  /** PV数と状態を取得します */
  def findMeta(): Future[ThreadMeta] = stub.getMeta().toFuture.map(SqlRow[ThreadMeta].decode)

  /**
    * PV数を加算します
    *
    * @param count 加算する数
    * @return 加算後のPV数
    */
  def addPageViews(count: Int): Future[Int] = stub.addPageViews(count).toFuture

  /**
    * 状態を変更します
    *
    * @param status 状態
    */
  def updateStatus(status: ThreadStatus): Future[Unit] = stub.setStatus(status.code).toFuture
}
