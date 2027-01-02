package io._3ch.ch3.model.auth

/**
  * 資格情報の種類
  *
  * codeを変えると発行済みの資格情報が使えなくなる
  *
  * @param code 鍵の導出に使う値
  */
enum CredentialKind(val code: String) {

  /** WrtAgreementKey Cookieに入れるセッション */
  case Session extends CredentialKind("session")

  /** 専ブラのメール欄に入れるトークン */
  case ClientToken extends CredentialKind("client_token")
}

/**
  * セッションや専ブラトークンの資格情報
  *
  * 平文を含むので、保存とログ出力をしないこと
  *
  * @param accountId 内部アカウントID
  * @param value 利用者に渡す平文
  * @param hash 照合用のハッシュ
  */
final case class Credential(accountId: String, value: String, hash: String) {

  /**
    * 平文を含まない文字列にします
    *
    * @return 伏せ字にした文字列
    */
  override def toString: String = s"Credential($accountId, ***)"
}
