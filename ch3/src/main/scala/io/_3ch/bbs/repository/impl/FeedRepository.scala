package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.entity.{FeedPost, NewPost, ThreadStatus}
import io._3ch.bbs.external.cloudflare.{BoardV2DoStub, WorkerEnv}
import io._3ch.bbs.external.sql.SqlRow
import EntityRows.given
import io._3ch.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * スレッドフィードのリポジトリ
  */
object FeedRepository {

  /**
    * 総合フィードを持つBoard DOの名前
    *
    * 板IDには使えない文字を含む
    */
  private val topFeedName = "__top_feed__"

  /**
    * フィードにレスを追加します
    *
    * 初めて載せるスレッドでは>>1も渡すこと
    * 削除後に遅れて届いたレスでスレッドが戻らないように、追加した後でBBS D1の状態を調べ、削除済みのスレッドはフィードから除く
    * 追加の前に調べると、調べてから追加するまでの間の削除を見落とす
    *
    * @param env Workersの実行環境
    * @param feed フィードの板ID（Noneは全板のスレッドを載せる総合フィード）
    * @param posts レス
    */
  def putPosts(env: WorkerEnv)(feed: Option[BoardId], posts: Vector[FeedPost]): Future[Unit] =
    for {
      _ <- stub(env, feed).putFeedPosts(posts.map(SqlRow[FeedPost].encode).toJSArray).toFuture
      threads <- Future.traverse(posts.map(post => (post.boardId, post.threadKey)).distinct)(ThreadRepository.find(env))
      deleted = threads.flatten.filter(_.status == ThreadStatus.Deleted)
      _ <- Future.traverse(deleted)(thread => deleteThread(env)(feed, thread.boardId, thread.threadKey))
    } yield ()

  /**
    * >>1に載せるPV数と同時接続数を更新します
    *
    * @param env Workersの実行環境
    * @param feed フィードの板ID（Noneは全板のスレッドを載せる総合フィード）
    * @param board 板ID
    * @param key スレッドキー
    * @param pv PV数
    * @param ccu 同時接続数
    */
  def updateCounts(env: WorkerEnv)(feed: Option[BoardId], board: BoardId, key: ThreadKey, pv: Int, ccu: Int): Future[Unit] =
    stub(env, feed).updateFeedCounts(board.value, key.value.toDouble, pv, ccu).toFuture

  /**
    * フィードを更新の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param feed フィードの板ID（Noneは全板のスレッドを載せる総合フィード）
    * @param limit スレッドの数
    * @param offset 飛ばすスレッドの数
    * @return スレッドごとに続くレス
    */
  def listThreads(env: WorkerEnv)(feed: Option[BoardId], limit: Int, offset: Int): Future[Vector[FeedPost]] =
    stub(env, feed).getFeed(limit, offset).toFuture.map(_.toVector.map(SqlRow[FeedPost].decode))

  /**
    * 新着レスを新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param feed フィードの板ID（Noneは全板のスレッドを載せる総合フィード）
    * @param limit 件数
    * @return 新着レス
    */
  def listNewPosts(env: WorkerEnv)(feed: Option[BoardId], limit: Int): Future[Vector[NewPost]] =
    stub(env, feed).getNewPosts(limit).toFuture.map(_.toVector.map(SqlRow[NewPost].decode))

  /**
    * スレッドを削除します
    *
    * BBS D1の状態を削除済みにした後に呼ぶこと
    *
    * @param env Workersの実行環境
    * @param feed フィードの板ID（Noneは全板のスレッドを載せる総合フィード）
    * @param board 板ID
    * @param key スレッドキー
    */
  def deleteThread(env: WorkerEnv)(feed: Option[BoardId], board: BoardId, key: ThreadKey): Future[Unit] =
    stub(env, feed).removeFeedThread(board.value, key.value.toDouble).toFuture

  private def stub(env: WorkerEnv, feed: Option[BoardId]): BoardV2DoStub =
    env.BOARD_DO.get(env.BOARD_DO.idFromName(feed.fold(topFeedName)(_.value)))
}
