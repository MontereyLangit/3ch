package io._3ch.bbs.model.auth

/**
  * 認証、登録、認証手段の変更を受け付けない理由
  *
  * @param code ログに保存し、APIの応答に使う値
  */
enum AuthRejection(val code: String) {

  /** 試行が多すぎる */
  case RateLimited extends AuthRejection("rate_limited")

  /** User-Agentが無い */
  case UserAgentMissing extends AuthRejection("user_agent_missing")

  /** 必要な設定が無く、この環境では使えない */
  case Unavailable extends AuthRejection("unavailable")

  /** Turnstileの検証に失敗した */
  case TurnstileFailed extends AuthRejection("turnstile_failed")

  /** 端末情報が無い */
  case DeviceMissing extends AuthRejection("device_missing")

  /** 端末情報が実在しない組み合わせか、ヘッダーと矛盾する */
  case DeviceRejected extends AuthRejection("device_rejected")

  /** 有効なセッションが要る */
  case SignInRequired extends AuthRejection("sign_in_required")

  /** アカウントが停止中か削除済み */
  case AccountUnavailable extends AuthRejection("account_unavailable")

  /** 正式登録済みなので、登録やClient-ID認証はできない */
  case AlreadyRegistered extends AuthRejection("already_registered")

  /** ユーザー名の書式が不正 */
  case UsernameInvalid extends AuthRejection("username_invalid")

  /** ユーザー名が使われているか、予約されている */
  case UsernameTaken extends AuthRejection("username_taken")

  /** メールアドレスの書式が不正 */
  case EmailInvalid extends AuthRejection("email_invalid")

  /** 確認コードが違うか、期限切れか、使用済み */
  case CodeInvalid extends AuthRejection("code_invalid")

  /** OAuthのやり取りが不正か、期限切れ */
  case OAuthFailed extends AuthRejection("oauth_failed")

  /** 連携しようとした外部アカウントが、他のアカウントに連携済み */
  case IdentityTaken extends AuthRejection("identity_taken")

  /** 信頼済みでないOAuthでの新規登録には、先にClient-ID認証が要る */
  case DeviceVerificationRequired extends AuthRejection("device_verification_required")

  /** アイコンがPNGでないか、大きすぎる */
  case IconInvalid extends AuthRejection("icon_invalid")

  /** 最後の認証手段か、対象が無いので解除できない */
  case NotRemovable extends AuthRejection("not_removable")
}
