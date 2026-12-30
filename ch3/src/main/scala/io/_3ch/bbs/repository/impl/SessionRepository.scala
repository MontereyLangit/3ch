package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.entity.{ClientToken, Session}
import io._3ch.bbs.external.cloudflare.{AccountV2DoStub, WorkerEnv}
import io._3ch.bbs.external.sql.SqlRow
import EntityRows.given

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * セッションと専ブラトークンのリポジトリ
  *
  * Account DOに持つ
  */
object SessionRepository {

  /**
    * Webのセッションを発行します
    *
    * 上限を超えたセッションは発行の古い順に失効する
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param session セッション
    * @param hash 照合用のハッシュ
    * @param limit 同時セッション数の上限
    */
  def issueSession(env: WorkerEnv)(accountId: String, session: Session, hash: String, limit: Int): Future[Unit] =
    stub(env, accountId).issueSession(SqlRow[Session].encode(session), hash, limit).toFuture

  /**
    * 専ブラトークンを発行します
    *
    * 上限を超えたトークンは発行の古い順に失効する
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param token 専ブラトークン
    * @param hash 照合用のハッシュ
    * @param limit 専ブラトークン数の上限
    */
  def issueClientToken(env: WorkerEnv)(accountId: String, token: ClientToken, hash: String, limit: Int): Future[Unit] =
    stub(env, accountId).issueClientToken(SqlRow[ClientToken].encode(token), hash, limit).toFuture

  /**
    * 専ブラトークンを専ブラに紐づけ、セッションを発行します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param session 発行するセッション。clientTokensIdとuserAgentを必ず持つこと
    * @param hash セッションの照合用のハッシュ
    * @param sessionLimit 同時セッション数の上限
    * @param tokenPerUaLimit 同じUser-Agentの専ブラトークン数の上限
    * @return 発行したか（使えないトークンならfalse）
    */
  def bindClientToken(env: WorkerEnv)(
      accountId: String,
      session: Session,
      hash: String,
      sessionLimit: Int,
      tokenPerUaLimit: Int
  ): Future[Boolean] =
    stub(env, accountId).bindClientToken(SqlRow[Session].encode(session), hash, sessionLimit, tokenPerUaLimit).toFuture

  /**
    * 照合用のハッシュからセッションを取得します
    *
    * 期限切れと失効済みも返す
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param hash 照合用のハッシュ
    * @return セッション
    */
  def findSession(env: WorkerEnv)(accountId: String, hash: String): Future[Option[Session]] =
    stub(env, accountId).findSession(hash).toFuture.map(_.toVector.map(SqlRow[Session].decode).headOption)

  /**
    * 照合用のハッシュから専ブラトークンを取得します
    *
    * 期限切れと失効済みも返す
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param hash 照合用のハッシュ
    * @return 専ブラトークン
    */
  def findClientToken(env: WorkerEnv)(accountId: String, hash: String): Future[Option[ClientToken]] =
    stub(env, accountId).findClientToken(hash).toFuture.map(_.toVector.map(SqlRow[ClientToken].decode).headOption)

  /**
    * すべてのセッションを発行の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return セッション
    */
  def findSessions(env: WorkerEnv)(accountId: String): Future[Vector[Session]] =
    stub(env, accountId).getSessions().toFuture.map(_.toVector.map(SqlRow[Session].decode))

  /**
    * すべての専ブラトークンを発行の新しい順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 専ブラトークン
    */
  def findClientTokens(env: WorkerEnv)(accountId: String): Future[Vector[ClientToken]] =
    stub(env, accountId).getClientTokens().toFuture.map(_.toVector.map(SqlRow[ClientToken].decode))

  /**
    * セッションと、紐づく専ブラトークンを失効させます
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param id セッションID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revokeSession(env: WorkerEnv)(accountId: String, id: String, now: Long): Future[Boolean] =
    stub(env, accountId).revokeSession(id, now.toDouble).toFuture

  /**
    * 専ブラトークンと、紐づくセッションを失効させます
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param id トークンID
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revokeClientToken(env: WorkerEnv)(accountId: String, id: String, now: Long): Future[Boolean] =
    stub(env, accountId).revokeClientToken(id, now.toDouble).toFuture

  private def stub(env: WorkerEnv, accountId: String): AccountV2DoStub = env.ACCOUNT_DO.get(env.ACCOUNT_DO.idFromName(accountId))
}
