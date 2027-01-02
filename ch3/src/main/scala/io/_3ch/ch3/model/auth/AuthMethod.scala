package io._3ch.ch3.model.auth

import io._3ch.ch3.model.entity.AccountAuthState

/**
  * 認証手段
  *
  * @param code ログに保存する値
  */
enum AuthMethod(val code: String) {

  /** 認証なし（専ブラの投稿確認だけ） */
  case Anonymous extends AuthMethod("anonymous")

  /** Turnstileと端末情報によるClient-ID認証 */
  case ClientId extends AuthMethod("client_id")

  /** メールのワンタイムパスワード */
  case Email extends AuthMethod("email")

  /** OAuth */
  case OAuth extends AuthMethod("oauth")

  /** 専ブラトークンの引換 */
  case ClientToken extends AuthMethod("client_token")
}

/**
  * アカウントが持つ認証手段の信頼度
  *
  * OAuthプロバイダの信頼度（0～10）と同じ尺度で比べる
  */
object AuthTrust {

  /** 端末情報の取得を免除し、Lvを10にするプロバイダの信頼度 */
  val Trusted = 10

  /** メール認証と、信頼済みでないOAuth、Client-IDで始まるLv */
  private val StandardLv = 3

  /** Client-ID認証の信頼度 */
  private val ClientIdTrust = 1

  /** メール認証の信頼度 */
  private val EmailTrust = 3

  /**
    * 最も信頼度の高い認証手段と、その信頼度を求めます
    *
    * 信頼度が同じならOAuthよりメールを優先する
    *
    * @param state アカウントが持つ認証手段
    * @return 認証手段と信頼度
    */
  def strongest(state: AccountAuthState): (AuthMethod, Int) = {
    val candidates = Vector(
      Option.when(state.hasEmail)(AuthMethod.Email -> EmailTrust),
      Option.when(state.oauthCount > 0)(AuthMethod.OAuth -> state.oauthTrust.getOrElse(0)),
      Option.when(state.hasClientId)(AuthMethod.ClientId -> ClientIdTrust)
    ).flatten
    candidates.maxByOption { case (_, trust) => trust }.getOrElse(AuthMethod.Anonymous -> 0)
  }

  /**
    * 認証手段に応じて、認証した時点で保証するLvを求めます
    *
    * 現在のLvがこれより高ければ下げないこと
    *
    * @param state アカウントが持つ認証手段
    * @return Lv
    */
  def guaranteedLv(state: AccountAuthState): Int = strongest(state) match {
    case (AuthMethod.Anonymous, _)      => 0
    case (_, trust) if trust >= Trusted => 10
    case _                              => StandardLv
  }
}
