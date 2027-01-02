package io._3ch.ch3.model.auth

/**
  * OAuthプロバイダが確認した外部アカウント
  *
  * issuerとsubjectの組で同じ利用者かを判断し、表示名では判断しない
  *
  * @param issuer 発行者
  * @param subject プロバイダ側の利用者ID
  * @param preferredUsername プロバイダ側のユーザー名
  */
final case class ExternalIdentity(issuer: String, subject: String, preferredUsername: Option[String])

/**
  * OAuthを始めた目的
  *
  * @param code 保存する値
  */
enum OAuthPurpose(val code: String) {

  /**
    * ログイン
    *
    * 連携が無ければ登録する
    */
  case SignIn extends OAuthPurpose("sign_in")

  /** ログイン中のアカウントへの連携の追加 */
  case Link extends OAuthPurpose("link")
}

/**
  * プロバイダに移動してから戻るまで保持する情報
  *
  * 暗号化したCookieに入れ、戻ったときに確かめる
  *
  * @param provider プロバイダの識別名
  * @param state 要求と応答を結び付ける値（UUID）
  * @param nonce IDトークンと要求を結び付ける値
  * @param verifier PKCEのcode_verifier
  * @param purpose 目的
  * @param returnPath 終わった後に戻るパス
  * @param accountId 連携を追加するアカウントの内部ID
  * @param expiresAt 期限（Unixミリ秒）
  */
final case class OAuthAttempt(
    provider: String,
    state: String,
    nonce: String,
    verifier: String,
    purpose: OAuthPurpose,
    returnPath: String,
    accountId: Option[String],
    expiresAt: Long
)

/**
  * OAuthで保持する情報の変換
  */
object OAuthAttempt {

  /** プロバイダに移動してから戻るまでの制限時間（ミリ秒） */
  val Lifetime = 600000L

  /**
    * 項目の区切り
    *
    * どの項目にも現れない制御文字
    */
  private val Separator = '\n'

  /**
    * 保存する文字列にします
    *
    * @param attempt 保持する情報
    * @return 文字列
    */
  def serialize(attempt: OAuthAttempt): String = Vector(
    attempt.provider,
    attempt.state,
    attempt.nonce,
    attempt.verifier,
    attempt.purpose.code,
    attempt.returnPath,
    attempt.accountId.getOrElse(""),
    attempt.expiresAt.toString
  ).mkString(Separator.toString)

  /**
    * 保存した文字列を読みます
    *
    * @param text 文字列
    * @return 保持する情報
    */
  def parse(text: String): Option[OAuthAttempt] = text.split(Separator) match {
    case Array(provider, state, nonce, verifier, purpose, returnPath, accountId, expiresAt) =>
      OAuthPurpose.values.find(_.code == purpose).zip(expiresAt.toLongOption).map { case (purpose, expiry) =>
        OAuthAttempt(provider, state, nonce, verifier, purpose, returnPath, Some(accountId).filter(_.nonEmpty), expiry)
      }
    case _ => None
  }
}
