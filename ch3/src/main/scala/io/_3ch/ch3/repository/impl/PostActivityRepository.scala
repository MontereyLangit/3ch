package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.{AccountExp, AccountPostAudit, LatestPost}
import io._3ch.ch3.external.cloudflare.{AccountV2DoStub, WorkerEnv}
import io._3ch.ch3.external.sql.SqlRow
import EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * アカウントごとの投稿規制の状態・経験値・最新投稿のリポジトリ
  *
  * Account DOに持つ
  */
object PostActivityRepository {

  /**
    * 書き込みを記録します
    *
    * 投稿規制の状態を置き換え、経験値・最新投稿・セッションの最終投稿時刻を更新する
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param audit 書き込み後の投稿規制の状態
    * @param post 投稿
    */
  def recordPost(env: WorkerEnv)(accountId: String, audit: AccountPostAudit, post: LatestPost): Future[Unit] =
    stub(env, accountId).recordPost(SqlRow[AccountPostAudit].encode(audit), SqlRow[LatestPost].encode(post)).toFuture

  /**
    * 投稿規制の状態を取得します
    *
    * まだ書き込みが無ければNone
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 投稿規制の状態
    */
  def findPostAudit(env: WorkerEnv)(accountId: String): Future[Option[AccountPostAudit]] =
    stub(env, accountId).getPostAudit().toFuture.map(_.toVector.map(SqlRow[AccountPostAudit].decode).headOption)

  /**
    * 経験値を取得します
    *
    * まだ無ければ、現在のLvがnowに始まったものとして作る
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param now 現在時刻（Unixミリ秒）
    * @return 経験値
    */
  def findExp(env: WorkerEnv)(accountId: String, now: Long): Future[AccountExp] =
    stub(env, accountId).getExp(now.toDouble).toFuture.map(SqlRow[AccountExp].decode)

  /**
    * Lvの変更に合わせて経験値を初期化します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param now 現在時刻（Unixミリ秒）
    */
  def resetExp(env: WorkerEnv)(accountId: String, now: Long): Future[Unit] = stub(env, accountId).resetExp(now.toDouble).toFuture

  /**
    * 最新投稿を新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param limit 件数
    * @param sessionId セッションID（Noneはアカウント全体）
    * @return 投稿
    */
  def listLatestPosts(env: WorkerEnv)(accountId: String, limit: Int, sessionId: Option[String]): Future[Vector[LatestPost]] =
    stub(env, accountId).getLatestPosts(limit, sessionId.orUndefined).toFuture.map(_.toVector.map(SqlRow[LatestPost].decode))

  private def stub(env: WorkerEnv, accountId: String): AccountV2DoStub = env.ACCOUNT_DO.get(env.ACCOUNT_DO.idFromName(accountId))
}
