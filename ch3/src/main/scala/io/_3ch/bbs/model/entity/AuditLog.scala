package io._3ch.bbs.domain.entity

/**
  * 記録する処理の結果
  *
  * @param code 保存する値
  */
enum LogResult(val code: String) {

  /** 成功 */
  case Success extends LogResult("success")

  /** 失敗 */
  case Failure extends LogResult("failure")
}

/**
  * セッションの記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param accountsId 内部アカウントID
  * @param sessionsId セッションID
  * @param event 出来事
  * @param authMethod 認証手段
  * @param ip 接続元IP
  * @param userAgent User-Agent
  * @param createdAt 記録時刻（Unixミリ秒）
  */
final case class SessionLog(
    id: String,
    accountsId: Option[String],
    sessionsId: Option[String],
    event: String,
    authMethod: Option[String],
    ip: Option[String],
    userAgent: Option[String],
    createdAt: Long
)

/**
  * 専ブラトークンの利用記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param accountsId 内部アカウントID
  * @param clientTokensId トークンID
  * @param sessionsId セッションID
  * @param result 結果
  * @param reason 失敗の理由
  * @param ip 接続元IP
  * @param userAgent User-Agent
  * @param createdAt 記録時刻（Unixミリ秒）
  */
final case class ClientTokenLog(
    id: String,
    accountsId: Option[String],
    clientTokensId: Option[String],
    sessionsId: Option[String],
    result: LogResult,
    reason: Option[String],
    ip: Option[String],
    userAgent: Option[String],
    createdAt: Long
)

/**
  * アカウント操作とLv変動の記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param accountsId 内部アカウントID
  * @param event 出来事
  * @param oldLv 変更前のLv
  * @param newLv 変更後のLv
  * @param detailsJson 詳細（認証情報を含めないこと）
  * @param createdAt 記録時刻（Unixミリ秒）
  */
final case class AccountLog(
    id: String,
    accountsId: Option[String],
    event: String,
    oldLv: Option[Int],
    newLv: Option[Int],
    detailsJson: Option[String],
    createdAt: Long
)

/**
  * メール送信の記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param emailVerificationsId メール認証ID
  * @param accountsId 内部アカウントID
  * @param recipientHash 宛先の鍵付きハッシュ
  * @param result 結果
  * @param reason 失敗の理由
  * @param createdAt 記録時刻（Unixミリ秒）
  */
final case class MailSendLog(
    id: String,
    emailVerificationsId: Option[String],
    accountsId: Option[String],
    recipientHash: Option[String],
    result: LogResult,
    reason: Option[String],
    createdAt: Long
)

/**
  * 認証失敗の記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param accountsId 内部アカウントID（特定できた場合のみ）
  * @param devicesId 端末ID（取得できた場合のみ）
  * @param ip 接続元IP
  * @param userAgent User-Agent
  * @param authMethod 認証手段
  * @param reason 失敗の理由
  * @param createdAt 記録時刻（Unixミリ秒）
  */
final case class AuthFailedLog(
    id: String,
    accountsId: Option[String],
    devicesId: Option[String],
    ip: String,
    userAgent: Option[String],
    authMethod: String,
    reason: String,
    createdAt: Long
)

/**
  * 管理者操作の記録
  *
  * @param id 記録ID（再送時も同じ値を使う）
  * @param accountsId 操作主体の内部アカウントID
  * @param roles 行使した権限と範囲（JSON）
  * @param operation 操作
  * @param targetType 対象の種類
  * @param targetId 対象のID
  * @param detailsJson 詳細（認証情報を含めないこと）
  * @param createdAt 操作時刻（Unixミリ秒）
  */
final case class AdminAudit(
    id: String,
    accountsId: String,
    roles: String,
    operation: String,
    targetType: Option[String],
    targetId: Option[String],
    detailsJson: Option[String],
    createdAt: Long
)
