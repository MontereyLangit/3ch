package io._3ch.bbs.repository

import io._3ch.bbs.domain.entity.{AccountExp, AccountPostAudit, ClientToken, LatestPost, Session}
import io._3ch.bbs.external.cloudflare.{AccountV2DoStub, WorkerEnv}
import io._3ch.bbs.repository.sql.SqlRow
import io._3ch.bbs.repository.sql.EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*

/**
  * アカウントのセッション・専ブラトークン・投稿規制の状態のリポジトリ
  *
  * @param accountId 内部アカウントID
  * @param env Workersの実行環境
  */
final class AccountV2Repository(accountId: String, env: WorkerEnv) {

  /** Account DOのスタブ */
  private val stub: AccountV2DoStub = env.ACCOUNT_DO.get(env.ACCOUNT_DO.idFromName(accountId))

  /**
    * Webのセッションを発行します
    *
    * 上限を超えたセッションは発行の古い順に失効する
    *
    * @param session セッション
    * @param hash 照合用のハッシュ
    * @param limit 同時セッション数の上限
    */
  def issueSession(session: Session, hash: String, limit: Int): Future[Unit] =
    stub.issueSession(SqlRow[Session].encode(session), hash, limit).toFuture

  /**
    * 専ブラトークンを発行します
    *
    * 上限を超えたトークンは発行の古い順に失効する
    *
    * @param token 専ブラトークン
    * @param hash 照合用のハッシュ
    * @param limit 専ブラトークン数の上限
    */
  def issueClientToken(token: ClientToken, hash: String, limit: Int): Future[Unit] =
    stub.issueClientToken(SqlRow[ClientToken].encode(token), hash, limit).toFuture

  /**
    * 専ブラトークンを専ブラに紐づけ、セッションを発行します
    *
    * @param session 発行するセッション。clientTokensIdとuserAgentを必ず持つこと
    * @param hash セッションの照合用のハッシュ
    * @param sessionLimit 同時セッション数の上限
    * @param tokenPerUaLimit 同じUser-Agentの専ブラトークン数の上限
    * @return 発行したか（使えないトークンならfalse）
    */
  def bindClientToken(session: Session, hash: String, sessionLimit: Int, tokenPerUaLimit: Int): Future[Boolean] =
    stub.bindClientToken(SqlRow[Session].encode(session), hash, sessionLimit, tokenPerUaLimit).toFuture

  /**
    * 照合用のハッシュからセッションを取得します
    *
    * 期限切れと失効済みも返す
    *
    * @param hash 照合用のハッシュ
    * @return セッション
    */
  def findSession(hash: String): Future[Option[Session]] =
    stub.findSession(hash).toFuture.map(_.toVector.map(SqlRow[Session].decode).headOption)

  /**
    * 照合用のハッシュから専ブラトークンを取得します
    *
    * 期限切れと失効済みも返す
    *
    * @param hash 照合用のハッシュ
    * @return 専ブラトークン
    */
  def findClientToken(hash: String): Future[Option[ClientToken]] =
    stub.findClientToken(hash).toFuture.map(_.toVector.map(SqlRow[ClientToken].decode).headOption)

  /** すべてのセッションを発行の新しい順に取得します */
  def findSessions(): Future[Vector[Session]] = stub.getSessions().toFuture.map(_.toVector.map(SqlRow[Session].decode))

  /** すべての専ブラトークンを発行の新しい順に取得します */
  def findClientTokens(): Future[Vector[ClientToken]] = stub.getClientTokens().toFuture.map(_.toVector.map(SqlRow[ClientToken].decode))

  /**
    * セッションと、紐づく専ブラトークンを失効させます
    *
    * @param id セッションID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revokeSession(id: String, now: Long): Future[Boolean] = stub.revokeSession(id, now.toDouble).toFuture

  /**
    * 専ブラトークンと、紐づくセッションを失効させます
    *
    * @param id トークンID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revokeClientToken(id: String, now: Long): Future[Boolean] = stub.revokeClientToken(id, now.toDouble).toFuture

  /**
    * 書き込みを記録します
    *
    * 投稿規制の状態を置き換え、経験値・最新投稿・セッションの最終投稿時刻を更新する
    *
    * @param audit 書き込み後の投稿規制の状態
    * @param post 投稿
    */
  def recordPost(audit: AccountPostAudit, post: LatestPost): Future[Unit] =
    stub.recordPost(SqlRow[AccountPostAudit].encode(audit), SqlRow[LatestPost].encode(post)).toFuture

  /** 投稿規制の状態を取得します。まだ書き込みが無ければNone */
  def findPostAudit(): Future[Option[AccountPostAudit]] =
    stub.getPostAudit().toFuture.map(_.toVector.map(SqlRow[AccountPostAudit].decode).headOption)

  /**
    * 経験値を取得します
    *
    * まだ無ければ、現在のLvがnowに始まったものとして作る
    *
    * @param now 現在時刻（Unixミリ秒）
    * @return 経験値
    */
  def findExp(now: Long): Future[AccountExp] = stub.getExp(now.toDouble).toFuture.map(SqlRow[AccountExp].decode)

  /**
    * Lvの変更に合わせて経験値を初期化します
    *
    * @param now 現在時刻（Unixミリ秒）
    */
  def resetExp(now: Long): Future[Unit] = stub.resetExp(now.toDouble).toFuture

  /**
    * 最新投稿を新しい順に取得します
    *
    * @param limit 件数
    * @param sessionId セッションID（Noneはアカウント全体）
    * @return 投稿
    */
  def findLatestPosts(limit: Int, sessionId: Option[String]): Future[Vector[LatestPost]] =
    stub.getLatestPosts(limit, sessionId.orUndefined).toFuture.map(_.toVector.map(SqlRow[LatestPost].decode))
}
