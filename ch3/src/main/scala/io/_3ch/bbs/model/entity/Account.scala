package io._3ch.bbs.model.entity

import io._3ch.common.model.BoardId

/**
  * 端末
  *
  * @param id 端末ID
  * @param fingerprint フィンガープリント
  * @param platform OSの種類
  * @param architecture CPUの種類
  * @param hardwareConcurrency 論理コア数
  * @param screenWidth 画面の幅
  * @param screenHeight 画面の高さ
  * @param createdAt 登録時刻（Unixミリ秒）
  */
final case class Device(
    id: String,
    fingerprint: String,
    platform: Option[String],
    architecture: Option[String],
    hardwareConcurrency: Option[Int],
    screenWidth: Option[Int],
    screenHeight: Option[Int],
    createdAt: Long
)

/**
  * アカウントの状態
  *
  * @param code 保存する値
  */
enum AccountStatus(val code: String) {

  /** 利用できる */
  case Active extends AccountStatus("active")

  /** 停止中 */
  case Suspended extends AccountStatus("suspended")

  /** 退会・削除済み */
  case Deleted extends AccountStatus("deleted")
}

/**
  * アカウント
  *
  * パスワードのハッシュは含めない（[[AccountCredential]]）
  *
  * @param id 内部アカウントID
  * @param username ユーザー名（正式登録前はNone）
  * @param devicesId 最初に紐づけた端末
  * @param name 表示名
  * @param email メールアドレス
  * @param emailVerifiedAt メール認証の時刻（Unixミリ秒）
  * @param clientId Client-ID認証時のUser-Agent
  * @param lv Lv
  * @param sessionLimit 同時セッション数の上限
  * @param clientTokenLimit 専ブラトークン数の上限
  * @param clientTokenPerUaLimit 同じUser-Agentの専ブラトークン数の上限
  * @param status 状態
  * @param note 運営用の備考
  * @param createdAt 作成時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class Account(
    id: String,
    username: Option[String],
    devicesId: Option[String],
    name: Option[String],
    email: Option[String],
    emailVerifiedAt: Option[Long],
    clientId: Option[String],
    lv: Int,
    sessionLimit: Int,
    clientTokenLimit: Int,
    clientTokenPerUaLimit: Int,
    status: AccountStatus,
    note: Option[String],
    createdAt: Long,
    updatedAt: Long
)

/**
  * ID/PASSログインの照合に使う資格情報
  *
  * @param id 内部アカウントID
  * @param password パスワードのハッシュ
  * @param status 状態
  * @param lv Lv
  */
final case class AccountCredential(id: String, password: Option[String], status: AccountStatus, lv: Int)

/**
  * アカウントが持つ認証手段
  *
  * @param id 内部アカウントID
  * @param status 状態
  * @param lv Lv
  * @param username ユーザー名
  * @param hasClientId Client-ID認証済みか
  * @param hasPassword パスワードがあるか
  * @param oauthCount 連携済みのOAuthの数
  * @param oauthTrust 有効なOAuthプロバイダの信頼度の最大値
  */
final case class AccountAuthState(
    id: String,
    status: AccountStatus,
    lv: Int,
    username: Option[String],
    hasClientId: Boolean,
    hasPassword: Boolean,
    oauthCount: Int,
    oauthTrust: Option[Int]
) {

  /**
    * どの認証手段も持たない未認証のアカウントか
    *
    * @return 未認証か
    */
  def isUnauthenticated: Boolean = !hasClientId && !hasPassword && oauthCount == 0
}

/**
  * アカウント検索の結果
  *
  * @param id 内部アカウントID
  * @param username ユーザー名
  * @param lv Lv
  * @param status 状態
  */
final case class AccountSummary(id: String, username: Option[String], lv: Int, status: AccountStatus)

/**
  * メール認証の用途
  *
  * @param code 保存する値
  */
enum EmailVerificationPurpose(val code: String) {

  /** 新規登録 */
  case Register extends EmailVerificationPurpose("register")

  /** メールアドレスの変更 */
  case Change extends EmailVerificationPurpose("change")
}

/**
  * メール認証
  *
  * トークンのハッシュは含めない
  *
  * @param id メール認証ID
  * @param accountsId 内部アカウントID
  * @param email 認証するメールアドレス
  * @param purpose 用途
  * @param attempts 失敗回数
  * @param createdAt 発行時刻（Unixミリ秒）
  * @param expiresAt 期限（Unixミリ秒）
  * @param consumedAt 使用時刻（Unixミリ秒）
  */
final case class EmailVerification(
    id: String,
    accountsId: String,
    email: String,
    purpose: EmailVerificationPurpose,
    attempts: Int,
    createdAt: Long,
    expiresAt: Long,
    consumedAt: Option[Long]
)

/**
  * OAuthプロバイダ
  *
  * @param id プロバイダID
  * @param name 表示名
  * @param issuer 発行者
  * @param trustLevel 信頼度（0～10）
  * @param isEnabled 有効か
  * @param createdAt 登録時刻（Unixミリ秒）
  * @param updatedAt 更新時刻（Unixミリ秒）
  */
final case class OAuthProvider(
    id: String,
    name: String,
    issuer: String,
    trustLevel: Int,
    isEnabled: Boolean,
    createdAt: Long,
    updatedAt: Long
)

/**
  * アカウントに連携したOAuthの認証情報
  *
  * @param id 認証情報ID
  * @param accountsId 内部アカウントID
  * @param oauthProvidersId プロバイダID
  * @param subject プロバイダ側の利用者ID
  * @param preferredUsername プロバイダ側のユーザー名
  * @param createdAt 連携時刻（Unixミリ秒）
  */
final case class OAuthIdentity(
    id: String,
    accountsId: String,
    oauthProvidersId: String,
    subject: String,
    preferredUsername: Option[String],
    createdAt: Long
)

/**
  * 権限
  *
  * @param code 保存する値（roles.id）
  */
enum Role(val code: String) {

  /** 規制 */
  case Regulater extends Role("REGULATER")

  /** 削除 */
  case Deleter extends Role("DELETER")

  /** 投稿者情報の閲覧 */
  case Inspector extends Role("INSPECTOR")
}

/**
  * アカウントに付与した権限
  *
  * @param id 付与ID
  * @param accountsId 内部アカウントID
  * @param rolesId 権限
  * @param targetBoards 対象の板（空は全板）
  * @param createdAt 付与時刻（Unixミリ秒）
  */
final case class AccountRole(id: String, accountsId: String, rolesId: Role, targetBoards: Vector[BoardId], createdAt: Long) {

  /**
    * 板で権限を行使できるかを判定します
    *
    * @param board 板ID
    * @return 行使できるか
    */
  def covers(board: BoardId): Boolean = targetBoards.isEmpty || targetBoards.contains(board)
}
