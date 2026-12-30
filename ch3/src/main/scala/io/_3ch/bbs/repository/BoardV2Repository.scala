package io._3ch.bbs.repository

import io._3ch.bbs.domain.entity.{FeedPost, NewPost, Thread, ThreadTatesugi, ThreadTatesugiMatch}
import io._3ch.bbs.external.cloudflare.{BoardV2DoStub, WorkerEnv}
import io._3ch.bbs.repository.sql.SqlRow
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * スレッドフィードのリポジトリ
  *
  * @param stub フィードを持つBoard DOのスタブ
  */
final class FeedRepository(stub: BoardV2DoStub) {

  /**
    * フィードにレスを追加します
    *
    * 初めて載せるスレッドでは>>1も渡すこと
    *
    * @param posts レス
    */
  def putPosts(posts: Vector[FeedPost]): Future[Unit] = stub.putFeedPosts(posts.map(SqlRow[FeedPost].encode).toJSArray).toFuture

  /**
    * >>1に載せるPV数と同時接続数を更新します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param pv PV数
    * @param ccu 同時接続数
    */
  def updateCounts(board: BoardId, key: ThreadKey, pv: Int, ccu: Int): Future[Unit] =
    stub.updateFeedCounts(board.value, key.value.toDouble, pv, ccu).toFuture

  /**
    * フィードを更新の新しい順に取得します
    *
    * @param limit スレッドの数
    * @param offset 飛ばすスレッドの数
    * @return スレッドごとに続くレス
    */
  def findThreads(limit: Int, offset: Int): Future[Vector[FeedPost]] =
    stub.getFeed(limit, offset).toFuture.map(_.toVector.map(SqlRow[FeedPost].decode))

  /**
    * 新着レスを新しい順に取得します
    *
    * @param limit 件数
    * @return 新着レス
    */
  def findNewPosts(limit: Int): Future[Vector[NewPost]] = stub.getNewPosts(limit).toFuture.map(_.toVector.map(SqlRow[NewPost].decode))

  /**
    * スレッドを削除します
    *
    * @param board 板ID
    * @param key スレッドキー
    */
  def deleteThread(board: BoardId, key: ThreadKey): Future[Unit] = stub.removeFeedThread(board.value, key.value.toDouble).toFuture
}

/**
  * 板のスレッド一覧・フィード・スレ立て履歴のリポジトリ
  *
  * @param board 板ID
  * @param env Workersの実行環境
  */
final class BoardV2Repository(board: BoardId, env: WorkerEnv) {

  /** Board DOのスタブ */
  private val stub: BoardV2DoStub = BoardV2Repository.stub(board.value, env)

  /** 板のフィード */
  val feed: FeedRepository = new FeedRepository(stub)

  /** スレッド一覧を更新の新しい順に取得します */
  def findThreads(): Future[Vector[Thread]] = stub.getThreads(board.value).toFuture.map(_.toVector.map(SqlRow[Thread].decode))

  /**
    * スレッドの変更を一覧に反映します
    *
    * BBS D1の更新後に呼ぶこと
    *
    * @param thread 変更後のスレッド
    */
  def putThread(thread: Thread): Future[Unit] = stub.putThread(SqlRow[Thread].encode(thread)).toFuture

  /** 一覧をBBS D1から読み直すようにします */
  def reloadThreads(): Future[Unit] = stub.clearThreads().toFuture

  /**
    * スレ立ての履歴を追加します
    *
    * @param entry スレ立ての履歴
    */
  def addThreadTatesugi(entry: ThreadTatesugi): Future[Unit] = stub.addThreadTatesugi(SqlRow[ThreadTatesugi].encode(entry)).toFuture

  /**
    * 直近のスレ立てに同じグループの記録があるかを調べます（BBS_THREAD_TATESUGI）
    *
    * @param count 直近の件数
    * @param asn 自律システム番号
    * @param region 都道府県
    * @param device 端末情報
    * @return 一致した項目
    */
  def findThreadTatesugi(count: Int, asn: Option[Long], region: Option[String], device: Option[String]): Future[ThreadTatesugiMatch] =
    stub.findThreadTatesugi(count, asn.map(_.toDouble).orUndefined, region.orUndefined, device.orUndefined).toFuture
      .map(SqlRow[ThreadTatesugiMatch].decode)
}

object BoardV2Repository {

  /** 総合フィードを持つBoard DOの名前。板IDには使えない文字を含む */
  private val topFeedName = "__top_feed__"

  /**
    * 総合フィードのリポジトリを取得します
    *
    * @param env Workersの実行環境
    * @return 全板のスレッドを載せるフィード
    */
  def topFeed(env: WorkerEnv): FeedRepository = new FeedRepository(stub(topFeedName, env))

  private def stub(name: String, env: WorkerEnv): BoardV2DoStub = env.BOARD_DO.get(env.BOARD_DO.idFromName(name))
}
