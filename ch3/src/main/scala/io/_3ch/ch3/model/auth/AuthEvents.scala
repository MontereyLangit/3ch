package io._3ch.ch3.model.auth

/**
  * セッションの記録に残す出来事
  *
  * @param code 保存する値
  */
enum SessionEvent(val code: String) {

  /** 発行（認証の成功） */
  case Issued extends SessionEvent("issued")

  /** 本人や管理者の操作、認証手段の変更による失効 */
  case Revoked extends SessionEvent("revoked")

  /** 同時セッション数か専ブラトークン数の上限を超えたことによる失効 */
  case LimitExceeded extends SessionEvent("limit_exceeded")

  /**
    * 確認メールの要求
    *
    * この時点ではセッションが無い
    */
  case EmailRequested extends SessionEvent("email_requested")
}

/**
  * アカウント操作の記録に残す出来事
  *
  * @param code 保存する値
  */
enum AccountEvent(val code: String) {

  /** 作成 */
  case Created extends AccountEvent("created")

  /** 専ブラトークンの発行 */
  case ClientTokenIssued extends AccountEvent("client_token_issued")

  /** 専ブラトークンの失効 */
  case ClientTokenRevoked extends AccountEvent("client_token_revoked")

  /** Client-ID認証 */
  case ClientIdVerified extends AccountEvent("client_id_verified")

  /** メールでの正式登録 */
  case EmailRegistered extends AccountEvent("email_registered")

  /** メールアドレスの変更か追加 */
  case EmailChanged extends AccountEvent("email_changed")

  /** ユーザー名の決定 */
  case UsernameChosen extends AccountEvent("username_chosen")

  /** OAuthの連携の追加 */
  case OAuthLinked extends AccountEvent("oauth_linked")

  /** OAuthの連携の解除 */
  case OAuthUnlinked extends AccountEvent("oauth_unlinked")

  /** 端末の紐づけ */
  case DeviceBound extends AccountEvent("device_bound")

  /**
    * 1台の端末に多くのアカウントがある状態
    *
    * 不正の疑いとして記録するが、拒否はしない
    */
  case DeviceShared extends AccountEvent("device_shared")

  /** Lvの変更 */
  case LvChanged extends AccountEvent("lv_changed")
}
