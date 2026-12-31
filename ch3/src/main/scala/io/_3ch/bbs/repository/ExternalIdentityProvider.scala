package io._3ch.bbs.repository

import io._3ch.bbs.model.auth.{ExternalIdentity, OAuthAttempt}

import scala.concurrent.Future

/**
  * 外部アカウントを確認するOAuthプロバイダ
  *
  * identifyは検証に失敗するとNone
  *
  * @param key URLに使う識別名
  * @param name 表示名
  * @param issuer 発行者
  * @param defaultTrust oauth_providersに登録が無いときに使う信頼度（0～10）
  * @param authorizeUrl 利用者を移動させるURLの組み立て（保持する情報、戻り先のURL）
  * @param identify 戻ったときのパラメータの検証と、外部アカウントの取得（パラメータ、保持した情報、戻り先のURL）
  */
final case class ExternalIdentityProvider(
    key: String,
    name: String,
    issuer: String,
    defaultTrust: Int,
    authorizeUrl: (OAuthAttempt, String) => Future[String],
    identify: (Map[String, String], OAuthAttempt, String) => Future[Option[ExternalIdentity]]
)
