package io._3ch.ch3.service.auth

import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.ch3.model.auth.*
import io._3ch.ch3.model.entity.{AccountSummary, AccountStatus, EmailVerification, EmailVerificationPurpose, LogResult, MailSendLog}
import io._3ch.ch3.common.model.auth.EmailAddress

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * メールの確認コードによる登録、ログイン、メールアドレスの変更サービス
  *
  * どれも、確認コードを送る処理と、届いた確認コードを確かめる [[verify]] の2段階で行う
  * 登録済みのメールアドレスかどうかと、ログインのIDとメールアドレスが一致したかどうかは、応答から分からないようにする
  */
object EmailAuthService {
  import SignInService.*

  /** 暗号化の用途 */
  private val HandlePurpose = "email_verification"

  /** 期限切れの確認コードを、送信回数を数え終わるまで残しておく時間（ミリ秒） */
  private val Retention = 86400000L

  /** 1回に削除する期限切れの確認コードの数 */
  private val CleanupLimit = 20

  /**
    * 送るメール
    *
    * @param to 宛先
    * @param subject 件名
    * @param text 本文
    */
  final case class Mail(to: String, subject: String, text: String)

  /**
    * 依存関係
    *
    * @param signIn 認証に共通する依存関係
    * @param sendMail 送れたかを返すメール送信（送信先の設定が無ければNone）
    * @param isUsernameUsed ユーザー名が使われているかの確認（板名を含む）
    * @param findByEmail 確認済みのメールアドレスによるアカウントの取得
    * @param insertVerification 送信回数の上限内での確認コードの保存
    * @param confirmVerification 確認コードの試行（ID、ハッシュ、現在時刻、試せる回数）
    * @param invalidateVerifications アカウントの未使用の確認コードの無効化（内部アカウントID、現在時刻）
    * @param deleteExpired 古い確認コードの削除（この時刻より前に期限切れ、件数）
    * @param register 正式登録（内部アカウントID、ユーザー名、メールアドレス、現在時刻）
    * @param updateEmail メールアドレスの変更（内部アカウントID、メールアドレス、現在時刻）
    * @param addMailLog メール送信の記録の追加
    * @param seal 文字列の暗号化（用途、文字列）
    * @param open 暗号化した文字列の復号（用途、値）
    * @param mac 鍵付きハッシュ（用途、文字列）
    * @param newCode 確認コードの生成（桁数）
    * @param runInBackground 応答を待たせない処理の実行
    */
  final case class Dependencies(
      signIn: SignInService.Dependencies,
      sendMail: Option[Mail => Future[Boolean]],
      isUsernameUsed: String => Future[Boolean],
      findByEmail: String => Future[Option[AccountSummary]],
      insertVerification: (EmailVerification, String, Vector[(Long, Int)]) => Future[Boolean],
      confirmVerification: (String, String, Long, Int) => Future[Option[EmailVerification]],
      invalidateVerifications: (String, Long) => Future[Unit],
      deleteExpired: (Long, Int) => Future[Int],
      register: (String, String, String, Long) => Future[Boolean],
      updateEmail: (String, String, Long) => Future[Boolean],
      addMailLog: MailSendLog => Future[Unit],
      seal: (String, String) => Future[String],
      open: (String, String) => Future[Option[String]],
      mac: (String, String) => Future[String],
      newCode: Int => String,
      runInBackground: Future[Unit] => Unit
  )

  /**
    * 登録の入力
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstileToken Turnstileのトークン
    * @param device 端末情報
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class RegisterInput(
      username: String,
      email: String,
      turnstileToken: String,
      device: Option[DeviceObservation],
      client: AuthClient,
      current: Option[AuthContext]
  )

  /**
    * ログインの入力
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstileToken Turnstileのトークン
    * @param client 要求元
    */
  final case class LoginInput(username: String, email: String, turnstileToken: String, client: AuthClient)

  /**
    * メールアドレスの変更の入力
    *
    * @param email 新しいメールアドレス
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class ChangeInput(email: String, client: AuthClient, current: Option[AuthContext])

  /**
    * 確認コードの入力
    *
    * @param handle 確認コードを送ったときに返した値
    * @param code 確認コード
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class VerifyInput(handle: String, code: String, client: AuthClient, current: Option[AuthContext])

  /**
    * 確認コードを確かめるまで、利用者に預ける情報
    *
    * 暗号化して渡すので、利用者は読むことも変えることもできない
    *
    * @param verificationId メール認証ID
    * @param action 確かめた後の処理
    */
  private final case class Handle(verificationId: String, action: Action)

  /**
    * 確認コードを確かめた後の処理
    */
  private enum Action {

    /**
      * 登録
      *
      * @param username ユーザー名
      */
    case Register(username: String)

    /** ログイン */
    case Login

    /**
      * メールアドレスの変更
      *
      * @param accountId 変更するアカウントの内部ID
      */
    case Change(accountId: String)
  }

  /**
    * 登録の確認コードを送ります
    *
    * 未登録のアカウントのセッションがあれば、確認の後にそのアカウントを正式なアカウントにする
    * メールアドレスが登録済みの場合も同じ応答を返し、メールは送らない
    *
    * @param deps 依存関係
    * @return 入力から、verifyに渡す値か拒否の理由へのKleisli射
    */
  def requestRegister(deps: Dependencies): Kleisli[Future, RegisterInput, Either[AuthRejection, String]] = Kleisli { input =>
    val signIn = deps.signIn
    (for {
      _ <- require(deps.sendMail.nonEmpty, AuthRejection.Unavailable)
      _ <- admit(signIn, input.client, Some(AuthRatePolicy.EmailRequest))
      _ <- require(!input.current.exists(_.isRegistered), AuthRejection.AlreadyRegistered)
      username <- required(Username.parse(input.username), AuthRejection.UsernameInvalid)
      email <- required(EmailAddress.parse(input.email), AuthRejection.EmailInvalid)
      device <- checkDevice(signIn, input.device, input.client, AuthMethod.Email)
      _ <- verifyTurnstile(signIn, input.turnstileToken, input.client, AuthMethod.Email)
      _ <- run(logEmailRequest(signIn, input.client))
      used <- run(deps.isUsernameUsed(username.value))
      _ <- require(!used && !Username.isReserved(username), AuthRejection.UsernameTaken)
      verificationId = signIn.sessions.newId()
      handle <- run(seal(deps, Handle(verificationId, Action.Register(username.value))))
      _ = deps.runInBackground(for {
        accountId <- takeOver(signIn, input.current)
        _ <- bindDevice(signIn, accountId, device, input.device.exists(_.isPersonal))
        _ <- sendIfFree(deps, verificationId, accountId, email, EmailVerificationPurpose.Register, input.client)
      } yield ())
    } yield handle).value
  }

  /**
    * ログインの確認コードを送ります
    *
    * ユーザー名とメールアドレスの両方が1つの有効なアカウントのものであるときだけ送り、違っていても同じ応答を返す
    *
    * @param deps 依存関係
    * @return 入力から、verifyに渡す値か拒否の理由へのKleisli射
    */
  def requestLogin(deps: Dependencies): Kleisli[Future, LoginInput, Either[AuthRejection, String]] = Kleisli { input =>
    val signIn = deps.signIn
    (for {
      _ <- require(deps.sendMail.nonEmpty, AuthRejection.Unavailable)
      _ <- admit(signIn, input.client, Some(AuthRatePolicy.EmailRequest))
      username <- required(Username.parse(input.username), AuthRejection.UsernameInvalid)
      email <- required(EmailAddress.parse(input.email), AuthRejection.EmailInvalid)
      _ <- verifyTurnstile(signIn, input.turnstileToken, input.client, AuthMethod.Email)
      _ <- run(logEmailRequest(signIn, input.client))
      verificationId = signIn.sessions.newId()
      handle <- run(seal(deps, Handle(verificationId, Action.Login)))
      _ = deps.runInBackground(deps.findByEmail(email.value).flatMap {
        case Some(account) if account.username.exists(_.equalsIgnoreCase(username.value)) && account.status == AccountStatus.Active =>
          // メール認証の用途に「ログイン」は無いので、登録済みのアカウントの register をログインとして扱う
          send(deps, verificationId, account.id, email, EmailVerificationPurpose.Register)
        case account => logFailure(signIn, input.client, AuthMethod.Email, AuthRatePolicy.LoginMismatch, account.map(_.id))
      })
    } yield handle).value
  }

  /**
    * メールアドレスを変更するか追加するための確認コードを、新しいメールアドレスに送ります
    *
    * 正式登録済みで、ユーザー名を決めたアカウントだけが使える
    * 他のアカウントのメールアドレスでも同じ応答を返し、メールは送らない
    *
    * @param deps 依存関係
    * @return 入力から、verifyに渡す値か拒否の理由へのKleisli射
    */
  def requestChange(deps: Dependencies): Kleisli[Future, ChangeInput, Either[AuthRejection, String]] = Kleisli { input =>
    val signIn = deps.signIn
    (for {
      _ <- require(deps.sendMail.nonEmpty, AuthRejection.Unavailable)
      context <- required(input.current.filter(_.isRegistered), AuthRejection.SignInRequired)
      _ <- require(context.profile.account.username.nonEmpty, AuthRejection.UsernameInvalid)
      _ <- admit(signIn, input.client, Some(AuthRatePolicy.EmailRequest))
      email <- required(EmailAddress.parse(input.email), AuthRejection.EmailInvalid)
      _ <- run(logEmailRequest(signIn, input.client))
      verificationId = signIn.sessions.newId()
      handle <- run(seal(deps, Handle(verificationId, Action.Change(context.accountId))))
      _ = deps.runInBackground(
        sendIfFree(deps, verificationId, context.accountId, email, EmailVerificationPurpose.Change, input.client)
      )
    } yield handle).value
  }

  /**
    * 確認コードを確かめ、登録、ログイン、メールアドレスの変更を終えて、Webのセッションを発行します
    *
    * 確認コードは一度だけ使え、同時に送っても成功するのは1つだけ
    * 登録でユーザー名が先に使われていた場合は、確認コードの送信からやり直す
    *
    * @param deps 依存関係
    * @return 入力から、発行したセッションか拒否の理由へのKleisli射
    */
  def verify(deps: Dependencies): Kleisli[Future, VerifyInput, Either[AuthRejection, SessionService.Issued]] = Kleisli { input =>
    val signIn = deps.signIn
    def invalid[A](accountId: Option[String]): Result[A] =
      fail(signIn, input.client, AuthMethod.Email, AuthRejection.CodeInvalid, accountId)
    (for {
      _ <- admit(signIn, input.client)
      opened <- run(deps.open(HandlePurpose, input.handle).map(_.flatMap(parse)))
      handle <- opened.fold(invalid[Handle](None))(value => run(Future.successful(value)))
      _ <- handle.action match {
        case Action.Change(accountId) => require(input.current.exists(_.accountId == accountId), AuthRejection.SignInRequired)
        case _                        => run(Future.unit)
      }
      code <- OneTimeCode.parse(input.code).fold(invalid[String](None))(value => run(Future.successful(value)))
      hash <- run(codeHash(deps, handle.verificationId, code))
      now = signIn.sessions.nowMillis()
      tried <- run(deps.confirmVerification(handle.verificationId, hash, now, OneTimeCode.MaxAttempts))
      verification <- tried.filter(_.consumedAt.nonEmpty)
        .fold(invalid[EmailVerification](tried.map(_.accountsId)))(value => run(Future.successful(value)))
      accountId = verification.accountsId
      _ <- handle.action match {
        case Action.Login              => run(Future.unit)
        case Action.Register(username) => for {
            registered <- run(deps.register(accountId, username, verification.email, now))
            _ <- require(registered, AuthRejection.UsernameTaken)
            _ <- run(logAccount(signIn, accountId, AccountEvent.EmailRegistered, Map.empty))
          } yield ()
        case Action.Change(_) => for {
            changed <- run(deps.updateEmail(accountId, verification.email, now))
            _ <- if (changed) run(Future.unit) else invalid[Unit](Some(accountId))
            _ <- run(logAccount(signIn, accountId, AccountEvent.EmailChanged, Map.empty))
            _ = input.current.flatMap(_.profile.account.email).foreach(notifyChange(deps, _))
          } yield ()
      }
      _ <- run(deps.invalidateVerifications(accountId, now))
      issued <- complete(signIn, accountId, AuthMethod.Email, input.client, input.current)
    } yield issued).value
  }

  /**
    * メールアドレスが未登録なら、確認コードを送ります
    *
    * 登録済みのメールアドレスでも、要求したアカウントの送信回数は同じように消費する
    * 消費しないと、続けて自分宛てに要求したメールが届くかどうかで、登録済みかどうかが分かってしまう
    * メールアドレスの持ち主が送れる回数を減らさないように、宛先の代わりにメール認証IDを保存する
    *
    * @param deps 依存関係
    * @param verificationId メール認証ID
    * @param accountId 内部アカウントID
    * @param email 宛先
    * @param purpose メール認証の用途
    * @param client 要求元
    */
  private def sendIfFree(
      deps: Dependencies,
      verificationId: String,
      accountId: String,
      email: EmailAddress,
      purpose: EmailVerificationPurpose,
      client: AuthClient
  ): Future[Unit] = deps.findByEmail(email.value).flatMap {
    case None        => send(deps, verificationId, accountId, email, purpose)
    case Some(owner) =>
      val now = deps.signIn.sessions.nowMillis()
      val unused = EmailVerification(verificationId, accountId, verificationId, purpose, 0, now, now + OneTimeCode.Lifetime, None)
      for {
        hash <- codeHash(deps, verificationId, deps.signIn.sessions.newId())
        _ <- deps.insertVerification(unused, hash, OneTimeCode.SendLimits)
        _ <- logFailure(deps.signIn, client, AuthMethod.Email, AuthRatePolicy.EmailAlreadyRegistered, Some(owner.id))
      } yield ()
  }

  /**
    * それまでのメールアドレスに、変更されたことを知らせます
    *
    * 応答を待たせずに送る
    *
    * @param deps 依存関係
    * @param previous 変更前のメールアドレス
    */
  private def notifyChange(deps: Dependencies, previous: String): Unit = deps.sendMail.foreach { sendMail =>
    deps.runInBackground(sendMail(Mail(
      previous,
      "【３ちゃんねる】メールアドレスの変更",
      """アカウントのメールアドレスが変更されました。
        |
        |心当たりがない場合は、第三者がログインしている可能性があります。運営に連絡してください。
        |""".stripMargin
    )).map(_ => ()))
  }

  /**
    * 確認コードを保存して送り、結果を記録します
    *
    * 送信回数の上限を超えていれば送らない
    * 古くなった期限切れの確認コードも削除する
    *
    * @param deps 依存関係
    * @param verificationId メール認証ID
    * @param accountId 内部アカウントID
    * @param email 宛先
    * @param purpose メール認証の用途
    */
  private def send(
      deps: Dependencies,
      verificationId: String,
      accountId: String,
      email: EmailAddress,
      purpose: EmailVerificationPurpose
  ): Future[Unit] = {
    val now = deps.signIn.sessions.nowMillis()
    val code = deps.newCode(OneTimeCode.Digits)
    val verification = EmailVerification(verificationId, accountId, email.value, purpose, 0, now, now + OneTimeCode.Lifetime, None)
    for {
      hash <- codeHash(deps, verificationId, code)
      saved <- deps.insertVerification(verification, hash, OneTimeCode.SendLimits)
      sent <- if (saved) deps.sendMail.fold(Future.successful(false))(_(message(email, code))) else Future.successful(false)
      recipient <- deps.mac("mail_recipient", email.value)
      reason = if (!saved) Some("rate_limited") else Option.when(!sent)("send_failed")
      _ <- deps.addMailLog(MailSendLog(
        deps.signIn.sessions.newId(),
        Option.when(saved)(verificationId),
        Some(accountId),
        Some(recipient),
        if (reason.isEmpty) LogResult.Success else LogResult.Failure,
        reason,
        now
      ))
      _ <- deps.deleteExpired(now - Retention, CleanupLimit)
    } yield ()
  }

  private def message(email: EmailAddress, code: String): Mail = Mail(
    email.value,
    "【３ちゃんねる】確認コード",
    s"""確認コード: $code
       |
       |３ちゃんねる（https://3ch.io/）の画面に入力してください。有効期限は10分です。
       |確認コードを他の人に教えないでください。
       |心当たりがない場合は、このメールを破棄してください。
       |""".stripMargin
  )

  /**
    * 確認コードのハッシュを求めます
    *
    * 同じ確認コードでも要求ごとに違う値にする
    *
    * @param deps 依存関係
    * @param verificationId メール認証ID
    * @param code 確認コード
    * @return ハッシュ
    */
  private def codeHash(deps: Dependencies, verificationId: String, code: String): Future[String] =
    deps.mac("email_code", s"$verificationId:$code")

  private def seal(deps: Dependencies, handle: Handle): Future[String] = {
    val action = handle.action match {
      case Action.Register(username) => s"register:$username"
      case Action.Login              => "login:"
      case Action.Change(accountId)  => s"change:$accountId"
    }
    deps.seal(HandlePurpose, s"${handle.verificationId}:$action")
  }

  private def parse(text: String): Option[Handle] = text.split(":", -1) match {
    case Array(id, "register", username) => Some(Handle(id, Action.Register(username)))
    case Array(id, "login", _)           => Some(Handle(id, Action.Login))
    case Array(id, "change", accountId)  => Some(Handle(id, Action.Change(accountId)))
    case _                               => None
  }
}
