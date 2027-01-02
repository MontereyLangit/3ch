package io._3ch.ch3.service.auth

import cats.data.EitherT
import cats.instances.future.*
import io._3ch.ch3.model.auth.*
import io._3ch.ch3.model.entity.{AccountLog, AuthFailedLog, Device, SessionLog, SessionType}
import io._3ch.ch3.model.posting.KeyIp
import io._3ch.ch3.common.model.device.DeviceRejection

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * Client-ID、メール、OAuthの認証に共通する、試行制限、記録、端末の紐づけ、Webのセッション発行
  *
  * ハンドラからは直接使わない
  */
private[ch3] object SignInService {

  /** 記録せずに許す、端末1台あたりのアカウント数の上限 */
  private val DeviceAccountThreshold = 5

  /**
    * 依存関係
    *
    * @param sessions セッションの依存関係
    * @param verifyTurnstile Turnstileの検証（トークンと接続元IPを渡し、設定が無ければNone）
    * @param createAccount 未認証のアカウントの作成（内部アカウントID、端末ID、現在時刻）
    * @param updateLv Lvの変更（内部アカウントID、変更前、変更後、現在時刻）
    * @param resetExp Lvの変更に合わせた経験値の初期化（内部アカウントID、現在時刻）
    * @param registerDevice 端末の登録（同じ端末があれば、その端末IDを返す）
    * @param bindDevice 端末の初回の紐づけ（内部アカウントID、端末ID、現在時刻）
    * @param countDeviceAccounts 端末に紐づくアカウントの数の取得
    * @param countFailures 接続元の認証の失敗数の取得（IPキー、この時刻より後）
    * @param countSessionLogs 接続元のセッションの記録の数の取得（IPキー、出来事、認証手段、この時刻より後）
    * @param addAccountLog アカウント操作の記録の追加
    * @param addFailedLog 認証の失敗の記録の追加
    */
  final case class Dependencies(
      sessions: SessionService.Dependencies,
      verifyTurnstile: Option[(String, String) => Future[Boolean]],
      createAccount: (String, Option[String], Long) => Future[Unit],
      updateLv: (String, Int, Int, Long) => Future[Boolean],
      resetExp: (String, Long) => Future[Unit],
      registerDevice: Device => Future[Option[String]],
      bindDevice: (String, String, Long) => Future[Boolean],
      countDeviceAccounts: String => Future[Int],
      countFailures: (String, Long) => Future[Int],
      countSessionLogs: (String, SessionEvent, AuthMethod, Long) => Future[Int],
      addAccountLog: AccountLog => Future[Unit],
      addFailedLog: AuthFailedLog => Future[Unit]
  )

  /**
    * 拒否か結果を返す認証の処理
    */
  type Result[A] = EitherT[Future, AuthRejection, A]

  /**
    * 条件を満たさなければ拒否します
    *
    * @param condition 続ける条件
    * @param rejection 拒否の理由
    * @return 続けるか、拒否
    */
  def require(condition: Boolean, rejection: => AuthRejection): Result[Unit] = EitherT.cond[Future](condition, (), rejection)

  /**
    * 値が無ければ拒否します
    *
    * @param value 値
    * @param rejection 拒否の理由
    * @return 値か、拒否
    */
  def required[A](value: Option[A], rejection: => AuthRejection): Result[A] = EitherT.fromOption[Future](value, rejection)

  /**
    * 非同期の処理の結果を、拒否の無い結果にします
    *
    * @param value 処理
    * @return 処理の結果
    */
  def run[A](value: Future[A]): Result[A] = EitherT.right[AuthRejection](value)

  /**
    * 接続元の試行制限とUser-Agentを確かめます
    *
    * 制限中の試行は記録しない
    *
    * @param deps 依存関係
    * @param client 要求元
    * @param policy 失敗数のほかに確かめる制限
    * @return 続けるか、拒否
    */
  def admit(deps: Dependencies, client: AuthClient, policy: Option[AuthRatePolicy] = None): Result[Unit] = {
    val keyIp = KeyIp.of(client.ip)
    val since = deps.sessions.nowMillis() - AuthRatePolicy.Window
    val counted = policy.collect {
      case AuthRatePolicy.ClientIdIssue => (SessionEvent.Issued, AuthMethod.ClientId, AuthRatePolicy.ClientIdIssue)
      case AuthRatePolicy.EmailRequest  => (SessionEvent.EmailRequested, AuthMethod.Email, AuthRatePolicy.EmailRequest)
    }
    for {
      _ <- require(client.userAgent.trim.nonEmpty, AuthRejection.UserAgentMissing)
      failures <- run(deps.countFailures(keyIp, since))
      _ <- require(!AuthRatePolicy.Failure.exceeded(failures), AuthRejection.RateLimited)
      exceeded <- run(counted.fold(Future.successful(false)) { case (event, method, limit) =>
        deps.countSessionLogs(keyIp, event, method, since).map(limit.exceeded)
      })
      _ <- require(!exceeded, AuthRejection.RateLimited)
    } yield ()
  }

  /**
    * Turnstileのトークンを検証します
    *
    * 設定が無い環境では、検証を省かずに拒否する
    *
    * @param deps 依存関係
    * @param token Turnstileのトークン
    * @param client 要求元
    * @param method 認証手段
    * @return 続けるか、拒否
    */
  def verifyTurnstile(deps: Dependencies, token: String, client: AuthClient, method: AuthMethod): Result[Unit] = for {
    verify <- required(deps.verifyTurnstile, AuthRejection.Unavailable)
    verified <- run(verify(token, client.ip))
    _ <- if (verified) run(Future.unit) else fail[Unit](deps, client, method, AuthRejection.TurnstileFailed)
  } yield ()

  /**
    * 端末情報を照合し、保存できる端末にします
    *
    * @param deps 依存関係
    * @param observation 端末情報
    * @param client 要求元
    * @param method 認証手段
    * @return 端末か、拒否
    */
  def checkDevice(deps: Dependencies, observation: Option[DeviceObservation], client: AuthClient, method: AuthMethod): Result[Device] = {
    val device = observation.flatMap(_.toDevice(deps.sessions.newId(), deps.sessions.nowMillis()))
    observation.flatMap(_.check(client.userAgent)) match {
      case Some(reason) => fail(deps, client, method, AuthRejection.DeviceRejected, detail = Some(reason))
      case None => device.fold(fail[Device](deps, client, method, AuthRejection.DeviceMissing))(value => run(Future.successful(value)))
    }
  }

  /**
    * 端末を登録し、まだ端末の無いアカウントに紐づけます
    *
    * 紐づけ済みの端末は変えない
    * 個体に近い端末に多くのアカウントがあれば、拒否せずに記録する
    *
    * @param deps 依存関係
    * @param accountId 内部アカウントID
    * @param device 端末
    * @param personal 端末の情報がほぼ1台を指すか
    */
  def bindDevice(deps: Dependencies, accountId: String, device: Device, personal: Boolean): Future[Unit] =
    deps.registerDevice(device).flatMap(_.fold(Future.unit) { deviceId =>
      deps.bindDevice(accountId, deviceId, deps.sessions.nowMillis()).flatMap { bound =>
        if (!bound) Future.unit
        else for {
          _ <- logAccount(deps, accountId, AccountEvent.DeviceBound, Map("device_id" -> deviceId))
          accounts <- if (personal) deps.countDeviceAccounts(deviceId) else Future.successful(0)
          _ <- if (accounts <= DeviceAccountThreshold) Future.unit
          else logAccount(deps, accountId, AccountEvent.DeviceShared, Map("device_id" -> deviceId, "accounts" -> accounts.toString))
        } yield ()
      }
    })

  /**
    * 認証に使うアカウントの内部IDを決めます
    *
    * 有効なセッションの未登録のアカウントを引き継ぎ、無ければ新しく作る
    *
    * @param deps 依存関係
    * @param current 今のセッション
    * @return 内部アカウントID
    */
  def takeOver(deps: Dependencies, current: Option[AuthContext]): Future[String] =
    current.filterNot(_.isRegistered).fold {
      val id = deps.sessions.newId()
      for {
        _ <- deps.createAccount(id, None, deps.sessions.nowMillis())
        _ <- logAccount(deps, id, AccountEvent.Created, Map.empty)
      } yield id
    }(context => Future.successful(context.accountId))

  /**
    * 認証に成功したアカウントに、Webのセッションを発行します
    *
    * 認証手段が保証するLvより低ければ引き上げる
    * それまでのセッションは認証の前に盗まれていても使えないように失効させる
    *
    * @param deps 依存関係
    * @param accountId 内部アカウントID
    * @param method 使った認証手段
    * @param client 要求元
    * @param current 今のセッション
    * @return 発行したセッションか、拒否
    */
  def complete(
      deps: Dependencies,
      accountId: String,
      method: AuthMethod,
      client: AuthClient,
      current: Option[AuthContext]
  ): Result[SessionService.Issued] = for {
    found <- run(SessionService.findProfile(deps.sessions).run(accountId))
    profile <- found.filter(_.isActive).fold(
      fail[AccountProfile](deps, client, method, AuthRejection.AccountUnavailable, Some(accountId))
    )(value => run(Future.successful(value)))
    raised <- run(raiseLv(deps, profile))
    (own, others) = current.toList.partition(_.accountId == accountId)
    issued <- run(SessionService.issue(deps.sessions).run(
      SessionService.IssueInput(raised, SessionType.Web, method, client, own.headOption.map(_.session.id))
    ))
    _ <- run(others.headOption.fold(Future.successful(false)) { context =>
      SessionService.revoke(deps.sessions).run(SessionService.RevokeInput(context.accountId, context.session.id, client))
    })
  } yield issued

  /**
    * 認証の失敗を記録して拒否します
    *
    * @param deps 依存関係
    * @param client 要求元
    * @param method 認証手段
    * @param rejection 利用者に返す理由
    * @param accountId 特定できた内部アカウントID
    * @param detail 記録だけに残す、端末情報の照合の詳しい理由
    * @return 拒否
    */
  def fail[A](
      deps: Dependencies,
      client: AuthClient,
      method: AuthMethod,
      rejection: AuthRejection,
      accountId: Option[String] = None,
      detail: Option[DeviceRejection] = None
  ): Result[A] =
    EitherT(logFailure(deps, client, method, detail.fold(rejection.code)(_.code), accountId).map(_ => Left(rejection)))

  /**
    * 認証の失敗を記録します
    *
    * アカウントや端末を特定できなくても記録する
    *
    * @param deps 依存関係
    * @param client 要求元
    * @param method 認証手段
    * @param reason 理由のコード
    * @param accountId 特定できた内部アカウントID
    */
  def logFailure(deps: Dependencies, client: AuthClient, method: AuthMethod, reason: String, accountId: Option[String]): Future[Unit] =
    deps.addFailedLog(AuthFailedLog(
      deps.sessions.newId(),
      accountId,
      None,
      client.ip,
      Some(client.userAgent),
      method.code,
      reason,
      deps.sessions.nowMillis()
    ))

  /**
    * アカウント操作を記録します
    *
    * @param deps 依存関係
    * @param accountId 内部アカウントID
    * @param event 出来事
    * @param details 詳細（IDや件数だけを入れ、メールアドレスや認証情報を入れないこと）
    */
  def logAccount(deps: Dependencies, accountId: String, event: AccountEvent, details: Map[String, String]): Future[Unit] =
    addAccountLog(deps, accountId, event, None, None, details)

  /**
    * 確認メールの要求を記録します
    *
    * @param deps 依存関係
    * @param client 要求元
    */
  def logEmailRequest(deps: Dependencies, client: AuthClient): Future[Unit] = deps.sessions.addSessionLog(SessionLog(
    deps.sessions.newId(),
    None,
    None,
    SessionEvent.EmailRequested.code,
    Some(AuthMethod.Email.code),
    Some(client.ip),
    Some(client.userAgent),
    deps.sessions.nowMillis()
  ))

  /**
    * 認証手段が保証するLvまで引き上げます
    *
    * 下げることはない
    * 他の処理と重なって変えられなければ、そのままにする
    *
    * @param deps 依存関係
    * @param profile アカウント
    * @return 引き上げた後のアカウント
    */
  private def raiseLv(deps: Dependencies, profile: AccountProfile): Future[AccountProfile] = {
    val account = profile.account
    val target = AuthTrust.guaranteedLv(profile.state)
    val now = deps.sessions.nowMillis()
    if (target <= account.lv) Future.successful(profile)
    else for {
      // Lvを先に変えると、経験値の初期化に失敗したときに次の認証でやり直せない
      _ <- deps.resetExp(account.id, now)
      updated <- deps.updateLv(account.id, account.lv, target, now)
      _ <- if (updated) addAccountLog(deps, account.id, AccountEvent.LvChanged, Some(account.lv), Some(target), Map.empty)
      else Future.unit
    } yield if (updated) profile.copy(account = account.copy(lv = target)) else profile
  }

  private def addAccountLog(
      deps: Dependencies,
      accountId: String,
      event: AccountEvent,
      oldLv: Option[Int],
      newLv: Option[Int],
      details: Map[String, String]
  ): Future[Unit] = deps.addAccountLog(AccountLog(
    deps.sessions.newId(),
    Some(accountId),
    event.code,
    oldLv,
    newLv,
    AuditDetails.toJson(details),
    deps.sessions.nowMillis()
  ))
}
