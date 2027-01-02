package io._3ch.ch3.common.model.auth

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 認証状態
  *
  * turnstileSiteKeyが空の場合はTurnstile無効
  *
  * @param isEnabled 認証の有効フラグ
  * @param isRestricted アカウントが停止中か
  * @param account 現在のアカウント
  * @param turnstileSiteKey Turnstileのサイトキー
  * @param canUseEmail メール認証の有効フラグ
  * @param providers 利用可能なOAuthプロバイダ
  */
final case class AuthState(
    isEnabled: Boolean,
    isRestricted: Boolean,
    account: Option[AccountView],
    turnstileSiteKey: String,
    canUseEmail: Boolean,
    providers: List[OAuthProviderView]
) {

  /**
    * 操作に使える認証済みのアカウントを返します
    *
    * 停止中か、認証手段が無ければ None
    *
    * @return 認証済みのアカウント
    */
  def signedIn: Option[AccountView] = account.filter(account => account.isAuthenticated && !isRestricted)

  /**
    * プロバイダの表示名を返します
    *
    * 今は使えないプロバイダなら識別名のまま
    *
    * @param key プロバイダの識別名
    * @return 表示名
    */
  def providerName(key: String): String = providers.find(_.key == key).fold(key)(_.name)

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(
    enabled = isEnabled,
    status = if (isRestricted) "restricted" else if (account.isDefined) "active" else "anonymous",
    account = account.map(_.toJson).orNull,
    turnstileSiteKey = turnstileSiteKey,
    email = canUseEmail,
    providers = providers.map(_.toJson).toJSArray
  )
}

/**
  * アカウント
  *
  * @param isAuthenticated 認証手段を持つか
  * @param isRegistered メールまたはOAuthで本登録済みか
  * @param username ユーザーID
  * @param needsUsername ユーザーIDの設定が必要か
  * @param hasEmail メールアドレスを登録しているか
  * @param method 最も信頼度の高い認証手段
  * @param lv Lv
  * @param isStaff 管理の権限を持つか
  */
final case class AccountView(
    isAuthenticated: Boolean,
    isRegistered: Boolean,
    username: Option[String],
    needsUsername: Boolean,
    hasEmail: Boolean,
    method: String,
    lv: Int,
    isStaff: Boolean
) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(
    authenticated = isAuthenticated,
    registered = isRegistered,
    username = username.orUndefined,
    needsUsername = needsUsername,
    hasEmail = hasEmail,
    method = method,
    lv = lv,
    staff = Option.when(isStaff)(true).orUndefined
  )
}

/**
  * OAuthプロバイダ
  *
  * @param key 識別名
  * @param name 表示名
  */
final case class OAuthProviderView(key: String, name: String) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(key = key, name = name)
}

/**
  * ログイン中のセッション
  *
  * @param id セッションID
  * @param isClient 専ブラか
  * @param userAgent User-Agent
  * @param createdAt 発行時刻（Unixミリ秒）
  * @param expiresAt 期限（Unixミリ秒）
  * @param lastPosted 最終投稿時刻（Unixミリ秒）
  * @param isCurrent 今のセッションか
  */
final case class SessionView(
    id: String,
    isClient: Boolean,
    userAgent: String,
    createdAt: Double,
    expiresAt: Double,
    lastPosted: Option[Double],
    isCurrent: Boolean
) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(
    id = id,
    kind = if (isClient) "client" else "web",
    userAgent = userAgent,
    createdAt = createdAt,
    expiresAt = expiresAt,
    lastPosted = lastPosted.orUndefined,
    current = isCurrent
  )
}

/**
  * セッション一覧
  *
  * @param sessions 有効なセッション
  * @param limit 同時セッション数の上限
  */
final case class SessionList(sessions: List[SessionView], limit: Int) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(sessions = sessions.map(_.toJson).toJSArray, limit = limit)
}

/**
  * 専ブラ連携トークン
  *
  * @param id トークンID
  * @param state 状態
  * @param userAgent 連携した専ブラのUser-Agent
  * @param createdAt 発行時刻（Unixミリ秒）
  * @param expiresAt 期限（Unixミリ秒）
  * @param usedAt 連携した時刻（Unixミリ秒）
  */
final case class TokenView(
    id: String,
    state: ClientTokenState,
    userAgent: String,
    createdAt: Double,
    expiresAt: Double,
    usedAt: Option[Double]
) {

  /**
    * トークンが利用可能か判定します
    *
    * @return 未使用か連携済みならtrue
    */
  def isActive: Boolean = state == ClientTokenState.Unused || state == ClientTokenState.Linked

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(
    id = id,
    state = state.code,
    createdAt = createdAt,
    expiresAt = expiresAt,
    usedAt = usedAt.orUndefined,
    userAgent = userAgent
  )
}

/**
  * 専ブラ連携トークン一覧
  *
  * @param tokens トークン
  * @param limit 有効トークン数の上限
  * @param perUserAgentLimit 同一専ブラの有効トークン数の上限
  */
final case class TokenList(tokens: List[TokenView], limit: Int, perUserAgentLimit: Int) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(
    tokens = tokens.map(_.toJson).toJSArray,
    limit = limit,
    perUserAgentLimit = perUserAgentLimit
  )
}

/**
  * 発行した専ブラ連携トークン
  *
  * 平文は発行の応答でしか受け取れない
  * 平文は保存しないこと
  *
  * @param id トークンID
  * @param token 平文
  * @param expiresAt 未使用時の有効期限（Unixミリ秒）
  */
final case class IssuedToken(id: String, token: String, expiresAt: Double) {

  /**
    * 専ブラ連携時にメール欄に入れる鍵（!#token）を返します
    *
    * @return !# を付けた平文
    */
  def mailText: String = s"!#$token"

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(id = id, token = token, expiresAt = expiresAt)
}

/**
  * 連携中の外部アカウント
  *
  * @param id 連携ID
  * @param provider プロバイダの識別名
  * @param username 外部アカウントのユーザー名
  * @param createdAt 連携時刻（Unixミリ秒）
  */
final case class IdentityView(id: String, provider: String, username: String, createdAt: Double) {

  /**
    * 認証APIの応答用にJSONオブジェクトを返します
    *
    * @return 応答用のオブジェクト
    */
  def toJson: js.Object = js.Dynamic.literal(id = id, provider = provider, username = username, createdAt = createdAt)
}
