package io._3ch.bbs.service.auth

import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.`do`.SqliteTestKit
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.model.auth.{AccountProfile, AuthClient, AuthMethod}
import io._3ch.bbs.model.entity.SessionType
import io._3ch.bbs.repository.impl.AccountRepository

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 実際のリポジトリと DO を node:sqlite 上で動かし、時刻だけを差し替えた認証サービスの環境 */
final class AuthTestKit {
  val sqlite: SqliteTestKit.Env = new SqliteTestKit.Env()
  sqlite.worker.asInstanceOf[js.Dynamic].updateDynamic("AUTH_SECRET")("test-secret-test-secret-test-secret")
  val env: WorkerEnv = sqlite.worker

  /** 現在時刻。DO のアラームは実時刻を使うので、十分先の時刻から始める */
  var now: Long = AuthTestKit.Start

  private val assembled = AuthDependencies.from(env).getOrElse(throw new IllegalStateException("AUTH_SECRET"))
  val sessions: SessionService.Dependencies = assembled.sessions.copy(nowMillis = () => now)
  val tokens: ClientTokenService.Dependencies = assembled.clientTokens.copy(sessions = sessions)
  val posting: PostingAuthenticationService.Dependencies = assembled.posting.copy(sessions = sessions, tokens = tokens)

  val client: AuthClient = AuthClient("192.0.2.1", "Mozilla/5.0 Test")
  val browser: AuthClient = AuthClient("192.0.2.2", "Monazilla/1.00 Jane")

  /** Client-ID で認証したアカウントを作る */
  def clientAccount(): Future[AccountProfile] = {
    val id = sessions.newId()
    for {
      _ <- AccountRepository.create(env)(id, None, now)
      _ <- AccountRepository.authenticateClient(env)(id, client.userAgent, now)
      profile <- SessionService.findProfile(sessions).run(id)
    } yield profile.get
  }

  /** Web のセッションを発行する */
  def signIn(profile: AccountProfile, from: AuthClient = client): Future[SessionService.Issued] =
    SessionService.issue(sessions).run(SessionService.IssueInput(profile, SessionType.Web, AuthMethod.ClientId, from))

  /** Cookie を検証する */
  def resolve(cookie: String, from: AuthClient = client): Future[SessionService.Resolution] =
    SessionService.resolve(sessions).run(SessionService.Attempt(Some(cookie), from))

  /** LOGGING D1 の表を記録順に読む */
  def logs(table: String): Vector[Map[String, Any]] =
    sqlite.logging.prepare(s"SELECT * FROM $table ORDER BY rowid").all().toVector.map(_.toMap)

  /** 表の1列を記録順に読む */
  def column(table: String, name: String): Vector[Any] = logs(table).map(_(name))
}

object AuthTestKit {
  val Start = 4000000000000L
  val Day = 86400000L
}
