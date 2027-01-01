package io._3ch.bbsclient.account

/**
  * 認証の状態
  *
  * turnstileSiteKey が空なら、Turnstileは使えない
  *
  * @param isEnabled この環境で認証を使えるか
  * @param isRestricted アカウントが停止中か
  * @param account 今のアカウント
  * @param turnstileSiteKey Turnstileのサイトキー
  * @param canUseEmail メール認証を使えるか
  * @param providers 使えるOAuthプロバイダ
  */
private[bbsclient] final case class AuthState(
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
}

/**
  * アカウント
  *
  * @param isAuthenticated 認証手段を持つか
  * @param isRegistered メールかOAuthで正式に登録しているか
  * @param username ユーザーID
  * @param needsUsername ユーザーIDを決める必要があるか
  * @param hasEmail メールアドレスを登録しているか
  * @param method 最も信頼度の高い認証手段
  * @param lv Lv
  * @param isStaff 管理の権限を持つか
  */
private[bbsclient] final case class AccountView(
    isAuthenticated: Boolean,
    isRegistered: Boolean,
    username: Option[String],
    needsUsername: Boolean,
    hasEmail: Boolean,
    method: String,
    lv: Int,
    isStaff: Boolean
)

/**
  * OAuthプロバイダ
  *
  * @param key 識別名
  * @param name 表示名
  */
private[bbsclient] final case class OAuthProviderView(key: String, name: String)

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
private[bbsclient] final case class SessionView(
    id: String,
    isClient: Boolean,
    userAgent: String,
    createdAt: Double,
    expiresAt: Double,
    lastPosted: Option[Double],
    isCurrent: Boolean
)

/**
  * セッション一覧
  *
  * @param sessions 有効なセッション
  * @param limit 同時セッション数の上限
  */
private[bbsclient] final case class SessionList(sessions: List[SessionView], limit: Int)

/**
  * 専ブラ連携トークンの状態
  */
private[bbsclient] enum TokenState {
  case Unused
  case Linked
  case Expired
  case Revoked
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
private[bbsclient] final case class TokenView(
    id: String,
    state: TokenState,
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
  def isActive: Boolean = state == TokenState.Unused || state == TokenState.Linked
}

/**
  * 専ブラ連携トークン一覧
  *
  * @param tokens トークン
  * @param limit 有効なトークンの数の上限
  * @param perUserAgentLimit 同じ専ブラで使えるトークンの数の上限
  */
private[bbsclient] final case class TokenList(tokens: List[TokenView], limit: Int, perUserAgentLimit: Int)

/**
  * 発行した専ブラ連携トークン
  *
  * 平文は発行の応答でしか受け取れない
  * 平文は保存しないこと
  *
  * @param id トークンID
  * @param token 平文
  * @param expiresAt 使わなかったときの期限（Unixミリ秒）
  */
private[bbsclient] final case class IssuedToken(id: String, token: String, expiresAt: Double) {

  /**
    * 専ブラ連携時にメール欄に入れる鍵（!#token）を返します
    *
    * @return !# を付けた平文
    */
  def mailText: String = s"!#$token"
}

/**
  * 連携中の外部アカウント
  *
  * @param id 連携ID
  * @param provider プロバイダの識別名
  * @param username 外部アカウントのユーザー名
  * @param createdAt 連携時刻（Unixミリ秒）
  */
private[bbsclient] final case class IdentityView(id: String, provider: String, username: String, createdAt: Double)

/**
  * APIエラー
  *
  * @param code サーバーが返したコードか、通信や応答の読み取りの失敗を表す値
  */
private[bbsclient] final case class AuthError(code: String) {

  /**
    * 認証期限切れかどうか判定します
    *
    * @return codeが sign_in_required ならtrue
    */
  def isSignInRequired: Boolean = code == "sign_in_required"
}

/**
  * クライアント側で決める[[AuthError]]
  */
private[bbsclient] object AuthError {

  /** 通信の失敗 */
  val Network: AuthError = AuthError("network")

  /** 応答の形が想定と違う失敗 */
  val InvalidResponse: AuthError = AuthError("invalid_response")
}

/**
  * OAuthから戻ったときの結果
  */
private[bbsclient] enum OAuthReturn {

  /**
    * 成功
    *
    * @param suggestedUsername ユーザーIDの候補
    */
  case Completed(suggestedUsername: Option[String])

  /**
    * 失敗
    *
    * @param error 理由
    */
  case Failed(error: AuthError)
}

/**
  * [[OAuthReturn]]の読み取り
  */
private[bbsclient] object OAuthReturn {

  /**
    * URLのフラグメントからOAuthの認証結果を解析します
    *
    * @param hash URLの # を含む文字列
    * @param decode パーセントエンコーディングの復号
    * @return OAuthから戻ったときの結果
    */
  def parse(hash: String, decode: String => Option[String]): Option[OAuthReturn] = {
    val values = hash.stripPrefix("#").split("&").toList.flatMap { pair =>
      pair.split("=", 2) match {
        case Array(name, value) => decode(value).map(name -> _).toList
        case _                  => Nil
      }
    }.toMap
    values.get("auth_error").filter(_.nonEmpty).map(code => Failed(AuthError(code)))
      .orElse(values.get("auth").filter(_ == "ok").map(_ => Completed(values.get("username").filter(_.nonEmpty))))
  }
}
