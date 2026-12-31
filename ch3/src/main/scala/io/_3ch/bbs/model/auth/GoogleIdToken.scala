package io._3ch.bbs.model.auth

/**
  * GoogleのIDトークンのクレーム
  *
  * @param iss 発行者
  * @param aud 対象のクライアントID
  * @param sub 利用者ID
  * @param exp 期限（Unix秒）
  * @param iat 発行時刻（Unix秒）
  * @param nonce 要求と結び付ける値
  */
final case class GoogleIdToken(iss: String, aud: String, sub: String, exp: Double, iat: Double, nonce: String) {

  /**
    * 発行者、対象、期限、発行時刻、nonceを確かめます
    *
    * 署名は確かめないので、署名を検証した後に使うこと
    *
    * @param clientId 自分のクライアントID
    * @param nonce 要求に付けた値
    * @param now 現在時刻（Unixミリ秒）
    * @return 確認した外部アカウント
    */
  def verify(clientId: String, nonce: String, now: Long): Option[ExternalIdentity] = {
    val seconds = now / 1000d
    Option.when(
      GoogleIdToken.Issuers.contains(iss) && aud == clientId && exp > seconds && iat <= seconds + GoogleIdToken.ClockSkew &&
        this.nonce == nonce && sub.matches("[0-9A-Za-z_-]{1,255}")
    )(ExternalIdentity(GoogleIdToken.Issuer, sub, None))
  }
}

/**
  * GoogleのIDトークンの検証に使う値
  */
object GoogleIdToken {

  /** oauth_providersに登録する発行者 */
  val Issuer = "https://accounts.google.com"

  /**
    * issに入る値
    *
    * Googleはどちらの形も使う
    */
  private val Issuers = Set(Issuer, "accounts.google.com")

  /** 発行時刻に許す時計のずれ（秒） */
  private val ClockSkew = 300
}
