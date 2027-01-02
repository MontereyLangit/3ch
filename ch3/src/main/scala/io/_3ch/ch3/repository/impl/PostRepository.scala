package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.{Post, PostAppend, PosterLog, ThreadMeta, ThreadPostCount, ThreadState, ThreadStatus}
import io._3ch.ch3.external.cloudflare.{ThreadV2DoStub, WorkerEnv}
import io._3ch.ch3.external.sql.SqlRow
import EntityRows.given
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * スレッドのレス・投稿者情報・付帯情報のリポジトリ
  *
  * 正本はThread DOに持つ
  */
object PostRepository {

  /**
    * レスと投稿者情報を追記します
    *
    * レス番号は渡した値によらず、追記の時点で決まる
    * 追記の時点のスレッドの状態が expected と違えば追記しない
    * 同じObject IDのレスが保存済みなら、状態によらず追記しない
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param post レス
    * @param log 投稿者情報
    * @param expected 追記の条件とするスレッドの状態
    * @return 追記の結果
    */
  def append(env: WorkerEnv)(
      board: BoardId,
      key: ThreadKey,
      post: Post,
      log: PosterLog,
      expected: ThreadState
  ): Future[PostAppend] =
    stub(env, board, key).append(
      SqlRow[Post].encode(post),
      SqlRow[PosterLog].encode(log),
      SqlRow[ThreadState].encode(expected)
    ).toFuture.map(result =>
      result.resNo.toOption.fold(PostAppend.Conflict(SqlRow[ThreadState].decode(result.state)))(number =>
        if (result.stored) PostAppend.Stored(number) else PostAppend.Appended(number)
      )
    )

  /**
    * すべてのレスをレス番号順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @return レス
    */
  def listPosts(env: WorkerEnv)(board: BoardId, key: ThreadKey): Future[Vector[Post]] =
    stub(env, board, key).getPosts().toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * 範囲のレスをレス番号順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param from 先頭のレス番号
    * @param to 末尾のレス番号
    * @return レス
    */
  def listPostsBetween(env: WorkerEnv)(board: BoardId, key: ThreadKey, from: Int, to: Int): Future[Vector[Post]] =
    stub(env, board, key).getPostsBetween(from, to).toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * 最新のレスをレス番号順に取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param limit 件数
    * @return レス
    */
  def listLatestPosts(env: WorkerEnv)(board: BoardId, key: ThreadKey, limit: Int): Future[Vector[Post]] =
    stub(env, board, key).getLatestPosts(limit).toFuture.map(_.toVector.map(SqlRow[Post].decode))

  /**
    * レスの表示内容を差し替えます
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param post 差し替え後のレス
    * @return 差し替えたか
    */
  def replacePost(env: WorkerEnv)(board: BoardId, key: ThreadKey, post: Post): Future[Boolean] =
    stub(env, board, key).replacePost(SqlRow[Post].encode(post)).toFuture

  /**
    * >>1の本文の末尾に文字列を足します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param text 足す文字列（整形済み）
    * @return 足したか
    */
  def appendToFirstPost(env: WorkerEnv)(board: BoardId, key: ThreadKey, text: String): Future[Boolean] =
    stub(env, board, key).appendToFirstPost(text).toFuture

  /**
    * レスの投稿者情報を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param resNo レス番号
    * @return 保存期限内の投稿者情報
    */
  def findPosterLog(env: WorkerEnv)(board: BoardId, key: ThreadKey, resNo: Int): Future[Option[PosterLog]] =
    stub(env, board, key).getPosterLog(resNo).toFuture.map(_.toVector.map(SqlRow[PosterLog].decode).headOption)

  /**
    * アカウントまたはIPが同じ投稿者情報を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return レス番号順の投稿者情報
    */
  def listPosterLogs(env: WorkerEnv)(
      board: BoardId,
      key: ThreadKey,
      accountId: Option[String],
      ip: Option[String]
  ): Future[Vector[PosterLog]] =
    stub(env, board, key).getPosterLogs(accountId.orUndefined, ip.orUndefined).toFuture.map(_.toVector.map(SqlRow[PosterLog].decode))

  /**
    * 全レスの投稿者情報を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @return レス番号順の投稿者情報
    */
  def listAllPosterLogs(env: WorkerEnv)(board: BoardId, key: ThreadKey): Future[Vector[PosterLog]] =
    stub(env, board, key).getAllPosterLogs().toFuture.map(_.toVector.map(SqlRow[PosterLog].decode))

  /**
    * 別のスレッドのレスと投稿者情報を、レス番号を変えずに取り込みます
    *
    * レスが1つでもあれば取り込まない
    * 同じ移動元から取り込み済みなら、再実行とみなしてtrueを返す
    *
    * @param env Workersの実行環境
    * @param source 移動元の板IDとスレッドキー
    * @param board 板ID
    * @param key スレッドキー
    * @param posts レス
    * @param logs 投稿者情報
    * @return 同じ移動元の内容を、今回または以前に取り込んだか
    */
  def importPosts(env: WorkerEnv)(
      source: (BoardId, ThreadKey),
      board: BoardId,
      key: ThreadKey,
      posts: Vector[Post],
      logs: Vector[PosterLog]
  ): Future[Boolean] =
    stub(env, board, key).importPosts(
      name(source._1, source._2),
      posts.map(SqlRow[Post].encode).toJSArray,
      logs.map(SqlRow[PosterLog].encode).toJSArray
    ).toFuture

  /**
    * スレッド内の直近の書き込みを数えます
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @param limit 対象にする件数（timecount）
    * @param accountId 内部アカウントID
    * @param ip 接続元IP
    * @return 書き込み数
    */
  def countRecentPosts(env: WorkerEnv)(
      board: BoardId,
      key: ThreadKey,
      since: Long,
      limit: Int,
      accountId: Option[String],
      ip: Option[String]
  ): Future[ThreadPostCount] =
    stub(
      env,
      board,
      key
    ).countRecentPosts(since.toDouble, limit, accountId.orUndefined, ip.orUndefined).toFuture.map(SqlRow[ThreadPostCount].decode)

  /**
    * PV数と状態を取得します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @return PV数と状態
    */
  def findMeta(env: WorkerEnv)(board: BoardId, key: ThreadKey): Future[ThreadMeta] =
    stub(env, board, key).getMeta().toFuture.map(SqlRow[ThreadMeta].decode)

  /**
    * PV数を加算します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param count 加算する数
    * @return 加算後のPV数
    */
  def addPageViews(env: WorkerEnv)(board: BoardId, key: ThreadKey, count: Int): Future[Int] =
    stub(env, board, key).addPageViews(count).toFuture

  /**
    * 状態を変更します
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param key スレッドキー
    * @param status 状態
    */
  def updateStatus(env: WorkerEnv)(board: BoardId, key: ThreadKey, status: ThreadStatus): Future[Unit] =
    stub(env, board, key).setStatus(status.code).toFuture

  private def stub(env: WorkerEnv, board: BoardId, key: ThreadKey): ThreadV2DoStub =
    env.THREAD_DO.get(env.THREAD_DO.idFromName(name(board, key)))

  private def name(board: BoardId, key: ThreadKey): String = s"${board.value}/${key.value}"
}
