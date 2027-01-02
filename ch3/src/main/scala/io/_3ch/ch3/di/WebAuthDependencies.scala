package io._3ch.ch3.di

import hx4s.hono.ExecutionContext
import io._3ch.ch3.external.cloudflare.{MailMessage, MailSenderBinding, WorkerEnv}
import io._3ch.ch3.model.auth.AuthRatePolicy
import io._3ch.ch3.repository.ExternalIdentityProvider
import io._3ch.ch3.repository.impl.*
import io._3ch.ch3.service.auth.*
import io._3ch.ch3.util.AuthCrypto
import io._3ch.ch3.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/**
  * 認証画面のAPIで使うApplication Serviceの依存の組み立て
  *
  * @param env Workersの実行環境
  * @param ctx Workersの実行コンテキスト
  * @param hostname 要求のホスト名
  * @param base 投稿と共通の依存
  */
private[ch3] final class WebAuthDependencies(env: WorkerEnv, ctx: ExecutionContext, hostname: String, base: AuthDependencies) {

  /** 認証で使う暗号処理 */
  private val crypto = base.crypto

  /** Client-ID、メール、OAuthに共通する依存関係 */
  private val signIn: SignInService.Dependencies = SignInService.Dependencies(
    sessions = base.sessions,
    verifyTurnstile = env.TURNSTILE_SECRET_KEY.toOption.filter(_.nonEmpty).map(TurnstileRepository.verify(_, hostname)),
    createAccount = AccountRepository.create(env),
    updateLv = AccountRepository.updateLv(env),
    resetExp = PostActivityRepository.resetExp(env),
    registerDevice = DeviceRepository.register(env),
    bindDevice = AccountRepository.bindDevice(env),
    countDeviceAccounts = AccountRepository.listByDevice(env)(_).map(_.length),
    countFailures = AuditLogRepository.countFailuresByIp(env)(_, _, AuthRatePolicy.UncountedReasons),
    countSessionLogs = (keyIp, event, method, since) =>
      AuditLogRepository.countSessionLogsByIp(env)(keyIp, event.code, method.code, since),
    addAccountLog = base.clientTokens.addAccountLog,
    addFailedLog = log => base.keepGoing("auth_failed_logs", AuditLogRepository.add(env)(log))
  )

  /** Client-ID認証の依存関係 */
  val clientId: ClientIdService.Dependencies = ClientIdService.Dependencies(signIn, AccountRepository.authenticateClient(env))

  /** メール認証の依存関係 */
  val email: EmailAuthService.Dependencies = EmailAuthService.Dependencies(
    signIn = signIn,
    sendMail = env.MAIL_SENDER.toOption.map(sendMail),
    isUsernameUsed = isUsernameUsed,
    findByEmail = AccountRepository.findByVerifiedEmail(env),
    insertVerification = EmailVerificationRepository.insert(env),
    confirmVerification = EmailVerificationRepository.confirm(env),
    invalidateVerifications = EmailVerificationRepository.invalidate(env),
    deleteExpired = EmailVerificationRepository.deleteExpired(env),
    register = (accountId, username, email, now) =>
      AccountRepository.register(env)(accountId, username, email, now).flatMap(createActor(accountId, username)),
    updateEmail = AccountRepository.updateEmail(env),
    addMailLog = log => base.keepGoing("mail_send_logs", AuditLogRepository.add(env)(log)),
    seal = crypto.seal,
    open = crypto.open,
    mac = crypto.mac,
    newCode = AuthCrypto.randomDigits,
    runInBackground = runInBackground
  )

  /** 設定済みのOAuthプロバイダ */
  private val providers: Vector[ExternalIdentityProvider] =
    google.fold(Vector.empty[ExternalIdentityProvider])(Vector(_)) ++ MisskeyIdentityProvider.providers(env.MISSKEY_HOSTS.getOrElse(""))

  /** OAuthの依存関係 */
  val oauth: OAuthService.Dependencies = OAuthService.Dependencies(
    signIn = signIn,
    providers = providers,
    findProvider = OAuthRepository.findProvider(env),
    insertProvider = OAuthRepository.insertProvider(env),
    findAccount = OAuthRepository.findAccount(env),
    linkIdentity = OAuthRepository.linkIdentity(env),
    listIdentities = OAuthRepository.listIdentities(env),
    deleteIdentity = OAuthRepository.deleteIdentity(env)(_, _, providers.map(_.issuer)),
    seal = crypto.seal,
    open = crypto.open
  )

  /** アカウント設定の依存関係 */
  val account: AccountService.Dependencies = AccountService.Dependencies(
    signIn = signIn,
    tokens = base.clientTokens,
    isUsernameUsed = isUsernameUsed,
    chooseUsername = (accountId, username, now) =>
      AccountRepository.chooseUsername(env)(accountId, username, now).flatMap(createActor(accountId, username))
  )

  /** アイコンの設定の依存関係 */
  val icons: AccountIconService.Dependencies = AccountIconService.Dependencies(
    findName = AccountIconRepository.findName(env),
    saveName = AccountIconRepository.saveName(env),
    deleteName = AccountIconRepository.deleteName(env),
    saveImage = AccountIconRepository.saveImage(env),
    deleteImage = AccountIconRepository.deleteImage(env),
    newId = () => AuthCrypto.randomId(),
    nowMillis = base.sessions.nowMillis
  )

  private def google: Option[ExternalIdentityProvider] =
    env.GOOGLE_CLIENT_ID.toOption.zip(env.GOOGLE_CLIENT_SECRET.toOption)
      .filter { case (id, secret) => id.nonEmpty && secret.nonEmpty }
      .map { case (id, secret) => GoogleIdentityProvider.provider(id, secret, base.sessions.nowMillis) }

  private def sendMail(sender: MailSenderBinding)(mail: EmailAuthService.Mail): Future[Boolean] = Future.unit.flatMap { _ =>
    sender.send(new MailMessage {
      val to: String = mail.to
      val subject: String = mail.subject
      val text: String = mail.text
    }).toFuture.map(_ => true)
  }.recover { case NonFatal(_) => false }

  /**
    * ユーザー名が決まったアカウントの公開Actorを作ります
    *
    * @param accountId 内部アカウントID
    * @param username ユーザー名
    * @param decided ユーザー名が決まったか
    * @return ユーザー名が決まったか
    */
  private def createActor(accountId: String, username: String)(decided: Boolean): Future[Boolean] =
    if (decided) FederationDependencies.createPublicActor(env)(accountId, username).map(_ => true) else Future.successful(false)

  /**
    * ユーザー名が他のアカウントか板名に使われているかを調べます
    *
    * @param username ユーザー名
    * @return 使われているか
    */
  private def isUsernameUsed(username: String): Future[Boolean] = AccountRepository.existsUsername(env)(username).flatMap { used =>
    if (used) Future.successful(true)
    else BoardId.create(username).fold(_ => Future.successful(false), board => BoardRepository.find(env)(board).map(_.isDefined))
  }

  /**
    * 応答を返した後も続く処理にします
    *
    * 例外の内容には個人情報が入りうるので、失敗したことだけを残す
    *
    * @param work 続ける処理
    */
  private def runInBackground(work: Future[Unit]): Unit = ctx.waitUntil(work.recover { case NonFatal(_) =>
    js.Dynamic.global.console.error("""{"event":"auth_background_failed"}""")
    ()
  }.toJSPromise)
}
