package io._3ch.bbs.model.auth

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
}
