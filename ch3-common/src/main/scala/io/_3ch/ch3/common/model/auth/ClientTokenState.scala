package io._3ch.ch3.common.model.auth

/**
  * 本人に見せる専ブラトークンの状態
  *
  * @param code APIの応答に使う値
  */
enum ClientTokenState(val code: String) {

  /** まだどの専ブラでも使っていない */
  case Unused extends ClientTokenState("unused")

  /** 専ブラに連携している */
  case Linked extends ClientTokenState("linked")

  /** 期限切れ */
  case Expired extends ClientTokenState("expired")

  /** 失効済み */
  case Revoked extends ClientTokenState("revoked")
}
