package io._3ch.bbs.model.auth

/**
  * 接続元ごとの認証の試行制限
  *
  * 接続元はIPv4ならアドレス、IPv6なら先頭64ビットで数える
  * 直近1時間の記録を数える方式なので、同時に届いた要求はわずかに上限を超えることがある
  *
  * @param limit 直近1時間に許す回数
  */
enum AuthRatePolicy(val limit: Int) {

  /**
    * 認証の失敗
    *
    * 達すると、Client-ID、メール、OAuthの認証と専ブラトークンの発行を拒否する
    */
  case Failure extends AuthRatePolicy(20)

  /** 専ブラトークンの引換の失敗 */
  case ClientTokenFailure extends AuthRatePolicy(10)

  /** Client-ID認証 */
  case ClientIdIssue extends AuthRatePolicy(10)

  /** 未認証の専ブラのセッション発行 */
  case AnonymousIssue extends AuthRatePolicy(10)

  /** 確認メールの要求 */
  case EmailRequest extends AuthRatePolicy(10)

  /**
    * 上限に達しているかを判定します
    *
    * @param count 直近1時間の回数
    * @return 上限に達しているか
    */
  def exceeded(count: Int): Boolean = count >= limit
}

/**
  * 試行制限の共通の値
  */
object AuthRatePolicy {

  /** 数える期間（ミリ秒） */
  val Window = 3600000L

  /** 登録済みのメールアドレスでの、登録か変更の要求 */
  val EmailAlreadyRegistered = "email_already_registered"

  /** 一致しないユーザー名とメールアドレスでのログインの要求 */
  val LoginMismatch = "login_mismatch"

  /**
    * 失敗として数えない理由
    *
    * 数えると、制限に達するまでの回数から、メールアドレスが登録済みかどうかが分かってしまう
    * これらの要求は、確認メールの要求の回数で制限する
    */
  val UncountedReasons: Vector[String] = Vector(EmailAlreadyRegistered, LoginMismatch)
}
