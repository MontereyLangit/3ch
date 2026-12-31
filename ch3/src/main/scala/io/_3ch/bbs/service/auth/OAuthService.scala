package io._3ch.bbs.service.auth

import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.bbs.model.auth.*
import io._3ch.bbs.model.entity.{AccountSummary, OAuthIdentity, OAuthProvider}
import io._3ch.bbs.repository.ExternalIdentityProvider

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * OAuthによる登録とログイン、外部アカウントの連携と解除サービス
  *
  * 端末情報は受け取らず、取得も保存もしない
  */
object OAuthService {
  import SignInService.*

  /** 暗号化の用途 */
  private val AttemptPurpose = "oauth_attempt"

  /**
    * 依存関係
    *
    * @param signIn 認証に共通する依存関係
    * @param providers 設定済みのプロバイダ
    * @param findProvider 発行者による登録済みのプロバイダの取得
    * @param insertProvider プロバイダの登録（登録済みなら何もしない）
    * @param findAccount 外部アカウントに連携したアカウントの取得（プロバイダID、プロバイダ側の利用者ID）
    * @param linkIdentity 外部アカウントの連携（連携の内容、アカウントを新しく作るか）
    * @param listIdentities アカウントの連携の取得
    * @param deleteIdentity 連携の解除（連携ID、内部アカウントIDを渡し、最後の認証手段か対象が無ければfalse）
    * @param seal 文字列の暗号化（用途、文字列）
    * @param open 暗号化した文字列の復号（用途、値）
    */
  final case class Dependencies(
      signIn: SignInService.Dependencies,
      providers: Vector[ExternalIdentityProvider],
      findProvider: String => Future[Option[OAuthProvider]],
      insertProvider: OAuthProvider => Future[Unit],
      findAccount: (String, String) => Future[Option[AccountSummary]],
      linkIdentity: (OAuthIdentity, Boolean) => Future[Boolean],
      listIdentities: String => Future[Vector[OAuthIdentity]],
      deleteIdentity: (String, String) => Future[Boolean],
      seal: (String, String) => Future[String],
      open: (String, String) => Future[Option[String]]
  )

  /**
    * 開始の入力
    *
    * @param provider プロバイダの識別名
    * @param purpose 目的
    * @param returnPath 終わった後に戻るパス
    * @param callbackUrl プロバイダからの戻り先のURL
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class StartInput(
      provider: String,
      purpose: OAuthPurpose,
      returnPath: String,
      callbackUrl: String,
      client: AuthClient,
      current: Option[AuthContext]
  )

  /**
    * 開始の結果
    *
    * @param url 利用者を移動させるURL
    * @param attempt 戻るまでCookieに保存する、暗号化した値
    */
  final case class Started(url: String, attempt: String)

  /**
    * 完了の入力
    *
    * @param provider プロバイダの識別名
    * @param params 戻ったときのパラメータ
    * @param attempt Cookieに保存した値
    * @param callbackUrl プロバイダからの戻り先のURL
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class CallbackInput(
      provider: String,
      params: Map[String, String],
      attempt: Option[String],
      callbackUrl: String,
      client: AuthClient,
      current: Option[AuthContext]
  )

  /**
    * 完了の結果
    *
    * @param issued 発行したセッション
    * @param returnPath 戻るパス
    * @param suggestedUsername ユーザー名が未定のとき、初期候補にするプロバイダ側のユーザー名
    */
  final case class Completed(issued: SessionService.Issued, returnPath: String, suggestedUsername: Option[String])

  /**
    * 完了できなかった結果
    *
    * @param rejection 拒否の理由
    * @param returnPath 戻るパス
    */
  final case class Failed(rejection: AuthRejection, returnPath: String)

  /**
    * 連携の解除の入力
    *
    * @param accountId 内部アカウントID
    * @param identityId 連携ID
    */
  final case class UnlinkInput(accountId: String, identityId: String)

  /**
    * OAuthを始めます
    *
    * 連携の追加は、有効なセッションの認証済みのアカウントだけが使える
    *
    * @param deps 依存関係
    * @return 入力から、開始の結果か拒否の理由へのKleisli射
    */
  def start(deps: Dependencies): Kleisli[Future, StartInput, Either[AuthRejection, Started]] = Kleisli { input =>
    val sessions = deps.signIn.sessions
    val linking = input.purpose == OAuthPurpose.Link
    (for {
      _ <- admit(deps.signIn, input.client)
      _ <- require(!linking || input.current.exists(_.isAuthenticated), AuthRejection.SignInRequired)
      provider <- required(deps.providers.find(_.key == input.provider), AuthRejection.Unavailable)
      registered <- run(findOrRegister(deps, provider))
      _ <- require(registered.exists(_.isEnabled), AuthRejection.Unavailable)
      attempt = OAuthAttempt(
        provider.key,
        sessions.newId(),
        sessions.newId(),
        sessions.newId() + sessions.newId(),
        input.purpose,
        input.returnPath,
        input.current.filter(_ => linking).map(_.accountId),
        sessions.nowMillis() + OAuthAttempt.Lifetime
      )
      url <- run(provider.authorizeUrl(attempt, input.callbackUrl))
      sealedAttempt <- run(deps.seal(AttemptPurpose, OAuthAttempt.serialize(attempt)))
    } yield Started(url, sealedAttempt)).value
  }

  /**
    * プロバイダから戻った利用者を確かめ、登録、ログイン、連携のどれかを終えて、Webのセッションを発行します
    *
    * 連携済みの外部アカウントなら、そのアカウントでログインする
    * 連携が無ければ、未登録のアカウントのセッションを正式なアカウントにするか、新しいアカウントを作る
    * 連携の追加では、始めたときのアカウントに連携する
    * 信頼済みでないプロバイダでの新規登録は、先にClient-ID認証をした利用者だけに許す
    *
    * @param deps 依存関係
    * @return 入力から、完了の結果か拒否の理由へのKleisli射
    */
  def complete(deps: Dependencies): Kleisli[Future, CallbackInput, Either[Failed, Completed]] = Kleisli { input =>
    input.attempt.fold(Future.successful(Option.empty[String]))(deps.open(AttemptPurpose, _)).flatMap { opened =>
      val attempt = opened.flatMap(OAuthAttempt.parse)
        .filter(attempt => attempt.provider == input.provider && deps.signIn.sessions.nowMillis() < attempt.expiresAt)
      finish(deps, input, attempt).value.map(_.left.map(Failed(_, attempt.fold("/")(_.returnPath))))
    }
  }

  /**
    * 連携を追加した順に取得します
    *
    * @param deps 依存関係
    * @return 内部アカウントIDから連携へのKleisli射
    */
  def list(deps: Dependencies): Kleisli[Future, String, Vector[OAuthIdentity]] = Kleisli(deps.listIdentities)

  /**
    * 連携を解除します
    *
    * 最後の認証手段は解除しない
    * 解除してもLvは変えない
    *
    * @param deps 依存関係
    * @return 入力から、解除の完了か拒否の理由へのKleisli射
    */
  def unlink(deps: Dependencies): Kleisli[Future, UnlinkInput, Either[AuthRejection, Unit]] = Kleisli { input =>
    (for {
      deleted <- run(deps.deleteIdentity(input.identityId, input.accountId))
      _ <- require(deleted, AuthRejection.NotRemovable)
      _ <- run(logAccount(deps.signIn, input.accountId, AccountEvent.OAuthUnlinked, Map("identity_id" -> input.identityId)))
    } yield ()).value
  }

  private def finish(deps: Dependencies, input: CallbackInput, kept: Option[OAuthAttempt]): Result[Completed] = {
    val signIn = deps.signIn
    def refuse[A](rejection: AuthRejection, accountId: Option[String] = None): Result[A] =
      fail(signIn, input.client, AuthMethod.OAuth, rejection, accountId)
    for {
      _ <- admit(signIn, input.client)
      provider <- required(deps.providers.find(_.key == input.provider), AuthRejection.Unavailable)
      attempt <- kept.fold(refuse[OAuthAttempt](AuthRejection.OAuthFailed))(value => run(Future.successful(value)))
      _ <- require(
        attempt.accountId.forall(id => input.current.exists(context => context.accountId == id && context.isAuthenticated)),
        AuthRejection.SignInRequired
      )
      identified <- run(provider.identify(input.params, attempt, input.callbackUrl))
      identity <- identified.filter(_.issuer == provider.issuer)
        .fold(refuse[ExternalIdentity](AuthRejection.OAuthFailed))(value => run(Future.successful(value)))
      registered <- run(findOrRegister(deps, provider))
      row <- required(registered.filter(_.isEnabled), AuthRejection.Unavailable)
      existing <- run(deps.findAccount(row.id, identity.subject))
      accountId <- existing match {
        case Some(owner) =>
          if (attempt.accountId.forall(_ == owner.id)) run(Future.successful(owner.id))
          else refuse[String](AuthRejection.IdentityTaken, attempt.accountId)
        case None => link(deps, row, identity, attempt, input)
      }
      issued <- SignInService.complete(signIn, accountId, AuthMethod.OAuth, input.client, input.current)
    } yield Completed(
      issued,
      attempt.returnPath,
      identity.preferredUsername.filter(_ => issued.context.profile.account.username.isEmpty)
    )
  }

  /**
    * 外部アカウントを、連携先のアカウントに連携します
    *
    * 信頼済みでないプロバイダは、認証済みのセッションのアカウントにしか連携しない
    * 同時に届いた要求で先に連携されていれば拒否する
    *
    * @param deps 依存関係
    * @param provider プロバイダ
    * @param external 外部アカウント
    * @param attempt 保持していた情報
    * @param input 完了の入力
    * @return 連携先の内部アカウントIDか、拒否
    */
  private def link(
      deps: Dependencies,
      provider: OAuthProvider,
      external: ExternalIdentity,
      attempt: OAuthAttempt,
      input: CallbackInput
  ): Result[String] = {
    val signIn = deps.signIn
    // ログインの操作では、登録済みのアカウントに連携を追加しない
    val target = attempt.accountId.orElse(input.current.filterNot(_.isRegistered).map(_.accountId))
    val verified = input.current.exists(context => context.isAuthenticated && target.contains(context.accountId))
    val accountId = target.getOrElse(signIn.sessions.newId())
    val identity = OAuthIdentity(
      signIn.sessions.newId(),
      accountId,
      provider.id,
      external.subject,
      external.preferredUsername,
      signIn.sessions.nowMillis()
    )
    for {
      _ <- require(provider.trustLevel >= AuthTrust.Trusted || verified, AuthRejection.DeviceVerificationRequired)
      linked <- run(deps.linkIdentity(identity, target.isEmpty))
      _ <- if (linked) run(Future.unit) else fail[Unit](signIn, input.client, AuthMethod.OAuth, AuthRejection.IdentityTaken, target)
      _ <- run(if (target.isEmpty) logAccount(signIn, accountId, AccountEvent.Created, Map.empty) else Future.unit)
      _ <- run(
        logAccount(signIn, accountId, AccountEvent.OAuthLinked, Map("identity_id" -> identity.id, "provider_id" -> provider.id))
      )
    } yield accountId
  }

  /**
    * 登録済みのプロバイダを取得し、無ければ既定の信頼度で登録します
    *
    * @param deps 依存関係
    * @param provider 設定済みのプロバイダ
    * @return 登録済みのプロバイダ
    */
  private def findOrRegister(deps: Dependencies, provider: ExternalIdentityProvider): Future[Option[OAuthProvider]] =
    deps.findProvider(provider.issuer).flatMap {
      case None =>
        val now = deps.signIn.sessions.nowMillis()
        deps.insertProvider(OAuthProvider(provider.key, provider.name, provider.issuer, provider.defaultTrust, isEnabled = true, now, now))
          .flatMap(_ => deps.findProvider(provider.issuer))
      case found => Future.successful(found)
    }
}
