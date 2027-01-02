package io._3ch.ch3.service.auth

import io._3ch.ch3.di.AuthDependencies
import io._3ch.ch3.di.WebAuthDependencies
import io._3ch.ch3.`do`.SqliteTestKit
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.handler.HandlerTestKit
import io._3ch.ch3.model.auth.{AccountProfile, AuthClient, AuthMethod, DeviceObservation}
import io._3ch.ch3.model.entity.SessionType
import io._3ch.ch3.repository.impl.AccountRepository
import io._3ch.ch3.common.model.device.{ClientFingerprint, ClientHints}

import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 実際のリポジトリと DO を node:sqlite 上で動かし、時刻を差し替えられる認証サービスの環境
  */
final class AuthTestKit {
  val sqlite: SqliteTestKit.Env = new SqliteTestKit.Env()
  sqlite.worker.asInstanceOf[js.Dynamic].updateDynamic("AUTH_SECRET")("test-secret-test-secret-test-secret")
  val env: WorkerEnv = sqlite.worker

  /**
    * 現在時刻
    *
    * DO のアラームは実時刻を使うので、十分先の時刻から始める
    */
  var now: Long = AuthTestKit.Start

  private val assembled = AuthDependencies.from(env).getOrElse(throw new IllegalStateException("AUTH_SECRET"))
  val sessions: SessionService.Dependencies = assembled.sessions.copy(nowMillis = () => now)
  val tokens: ClientTokenService.Dependencies = assembled.clientTokens.copy(sessions = sessions)
  val posting: PostingAuthenticationService.Dependencies = assembled.posting.copy(sessions = sessions, tokens = tokens)

  /** 送信したメール */
  val mails: mutable.ArrayBuffer[EmailAuthService.Mail] = mutable.ArrayBuffer.empty
  private val background = mutable.ArrayBuffer.empty[Future[Unit]]
  private val web = new WebAuthDependencies(env, HandlerTestKit.ctx, "www.3ch.io", assembled)

  /** "ok" だけを正しい Turnstile のトークンとする */
  val signInDeps: SignInService.Dependencies =
    web.clientId.signIn.copy(sessions = sessions, verifyTurnstile = Some((token, _) => Future.successful(token == "ok")))
  val clientId: ClientIdService.Dependencies = web.clientId.copy(signIn = signInDeps)
  val email: EmailAuthService.Dependencies = web.email.copy(
    signIn = signInDeps,
    sendMail = Some { mail => mails += mail; Future.successful(true) },
    runInBackground = work => background += work
  )
  val oauth: OAuthService.Dependencies = web.oauth.copy(signIn = signInDeps)
  val account: AccountService.Dependencies = web.account.copy(signIn = signInDeps, tokens = tokens)

  /**
    * 応答の後に続く処理が終わるのを待ちます
    */
  def settle(): Future[Unit] = Future.sequence(background.toVector).map(_ => background.clear())

  /**
    * 最後に送ったメールの確認コードを返します
    */
  def lastCode: String = "[0-9]{8}".r.findFirstIn(mails.last.text).get

  val client: AuthClient = AuthClient("192.0.2.1", "Mozilla/5.0 Test")
  val browser: AuthClient = AuthClient("192.0.2.2", "Monazilla/1.00 Jane")

  /**
    * Client-ID で認証したアカウントを作ります
    */
  def clientAccount(): Future[AccountProfile] = {
    val id = sessions.newId()
    for {
      _ <- AccountRepository.create(env)(id, None, now)
      _ <- AccountRepository.authenticateClient(env)(id, client.userAgent, now)
      profile <- SessionService.findProfile(sessions).run(id)
    } yield profile.get
  }

  /**
    * Web のセッションを発行します
    */
  def signIn(profile: AccountProfile, from: AuthClient = client): Future[SessionService.Issued] =
    SessionService.issue(sessions).run(SessionService.IssueInput(profile, SessionType.Web, AuthMethod.ClientId, from, None))

  /**
    * Cookie を検証します
    */
  def resolve(cookie: String, from: AuthClient = client): Future[SessionService.Resolution] =
    SessionService.resolve(sessions).run(SessionService.Attempt(Some(cookie), from))

  /**
    * LOGGING D1 の表を記録順に読み取ります
    */
  def logs(table: String): Vector[Map[String, Any]] =
    sqlite.logging.prepare(s"SELECT * FROM $table ORDER BY rowid").all().toVector.map(_.toMap)

  /**
    * 表の1列を記録順に読み取ります
    */
  def column(table: String, name: String): Vector[Any] = logs(table).map(_(name))
}

object AuthTestKit {

  /** client の User-Agent と矛盾しない端末 */
  val device: DeviceObservation = DeviceObservation(
    ClientFingerprint(os = "Mozilla/5.0 Test", cores = 8, screen = "1920x1080", arch = "Win32", webgl = "Intel"),
    ClientHints(cpuArch = "x86")
  )
  val Start = 4000000000000L
  val Day = 86400000L
}
