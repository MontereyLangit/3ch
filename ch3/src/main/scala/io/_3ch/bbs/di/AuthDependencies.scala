package io._3ch.bbs.di

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.model.auth.{AuthMethod, CredentialKind, SessionEvent}
import io._3ch.bbs.repository.impl.{AccountRepository, AuditLogRepository, RoleRepository, SessionRepository}
import io._3ch.bbs.service.auth.{ClientTokenService, PostingAuthenticationService, SessionService}
import io._3ch.bbs.util.AuthCrypto

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

/**
  * 認証のApplication Serviceの依存の組み立て
  *
  * @param env Workersの実行環境
  * @param crypto 認証で使う暗号処理
  */
private[bbs] final class AuthDependencies private (env: WorkerEnv, val crypto: AuthCrypto) {

  /** セッションの依存関係 */
  val sessions: SessionService.Dependencies = SessionService.Dependencies(
    issueCredential = crypto.issueCredential(CredentialKind.Session, _),
    readCredential = crypto.readCredential(CredentialKind.Session, _),
    findAccount = AccountRepository.find(env),
    findAuthState = AccountRepository.findAuthState(env),
    listRoles = RoleRepository.listByAccount(env),
    findSession = SessionRepository.findSession(env),
    insertSession = SessionRepository.issueSession(env),
    renewSession = SessionRepository.renewSession(env),
    revokeSession = SessionRepository.revokeSession(env),
    revokeSessions = SessionRepository.revokeSessions(env),
    listSessions = SessionRepository.listSessions(env),
    addSessionLog = log => keepGoing("session_logs", AuditLogRepository.add(env)(log)),
    newId = () => AuthCrypto.randomId(),
    nowMillis = () => js.Date.now().toLong
  )

  /** 専ブラトークンの依存関係 */
  val clientTokens: ClientTokenService.Dependencies = ClientTokenService.Dependencies(
    sessions = sessions,
    issueCredential = crypto.issueCredential(CredentialKind.ClientToken, _),
    readCredential = crypto.readCredential(CredentialKind.ClientToken, _),
    insertToken = SessionRepository.issueClientToken(env),
    bindToken = SessionRepository.bindClientToken(env),
    findToken = SessionRepository.findClientToken(env),
    listTokens = SessionRepository.listClientTokens(env),
    revokeToken = SessionRepository.revokeClientToken(env),
    countFailures = AuditLogRepository.countClientTokenFailuresByIp(env),
    addTokenLog = log => keepGoing("client_token_logs", AuditLogRepository.add(env)(log)),
    addAccountLog = log => keepGoing("account_logs", AuditLogRepository.add(env)(log))
  )

  /** 投稿の認証の依存関係 */
  val posting: PostingAuthenticationService.Dependencies = PostingAuthenticationService.Dependencies(
    sessions = sessions,
    tokens = clientTokens,
    createAccount = AccountRepository.create(env),
    countIssued = countIssued
  )

  private def countIssued(keyIp: String, method: AuthMethod, since: Long): Future[Int] =
    AuditLogRepository.countSessionLogsByIp(env)(keyIp, SessionEvent.Issued.code, method.code, since)

  /**
    * 記録の失敗で認証を止めないようにします
    *
    * 失敗した表の名前だけをWorkers Logsに残す
    *
    * @param table 表の名前
    * @param saved 記録の保存
    * @return 記録に失敗しても成功するFuture
    */
  def keepGoing(table: String, saved: Future[Unit]): Future[Unit] = saved.recover { case NonFatal(_) =>
    js.Dynamic.global.console.error(s"""{"event":"auth_log_failed","table":"$table"}""")
    ()
  }
}

/**
  * 認証の依存の生成
  */
private[bbs] object AuthDependencies {

  /** AUTH_SECRETに求める最小の文字数 */
  private val MinSecretLength = 32

  /**
    * 実行環境から依存を組み立てます
    *
    * AUTH_SECRETが無いか短すぎる場合は認証を使えないので、None
    *
    * @param env Workersの実行環境
    * @return 認証の依存
    */
  def from(env: WorkerEnv): Option[AuthDependencies] =
    env.AUTH_SECRET.toOption.filter(_.length >= MinSecretLength).map(secret => new AuthDependencies(env, new AuthCrypto(secret)))
}
