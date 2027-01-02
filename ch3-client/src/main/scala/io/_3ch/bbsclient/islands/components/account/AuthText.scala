package io._3ch.bbsclient.islands.components.account

import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.model.auth.AuthError

/**
  * 認証画面の文言
  */
private[bbsclient] object AuthText {

  /**
    * 指定したAPIエラーの文言を返します
    *
    * @param error APIエラー
    * @return 文言
    */
  def message(error: AuthError): String = error.code match {
    case "rate_limited"                 => "試行回数が多すぎます。しばらく待ってからやり直してください。"
    case "user_agent_missing"           => "ブラウザの情報を確認できません。別のブラウザで開き直してください。"
    case "unavailable"                  => "現在この操作を受け付けられません。時間をおいてやり直してください。"
    case "turnstile_failed"             => "人間であることを確認できませんでした。確認欄をもう一度操作してください。"
    case "device_missing"               => "端末の情報を取得できませんでした。ページを再読み込みしてやり直してください。"
    case "device_rejected"              => "このブラウザでは認証できません。「PC版サイト」の表示やUser-Agentを変える拡張機能をオフにしてください。"
    case "sign_in_required"             => "認証の有効期限が切れました。もう一度ログインしてください。"
    case "account_unavailable"          => "このアカウントは現在利用できません。"
    case "already_registered"           => "すでに登録が済んでいます。"
    case "username_invalid"             => "ユーザーIDは半角の英小文字・数字・_ の3〜16文字で入力してください。"
    case "username_taken"               => "このユーザーIDは使えません。別のIDにしてください。"
    case "email_invalid"                => "メールアドレスを確認してください。"
    case "code_invalid"                 => "確認コードが違うか、期限が切れています。入力し直すか、コードを送り直してください。"
    case "oauth_failed"                 => "外部アカウントでの認証を完了できませんでした。もう一度やり直してください。"
    case "identity_taken"               => "この外部アカウントは、すでに別のアカウントに連携されています。"
    case "device_verification_required" => "先に「認証のみ」で認証を済ませてから、もう一度外部アカウントを選んでください。"
    case "not_removable"                => "最後のログイン方法は解除できません。先に別のログイン方法を追加してください。"
    case "icon_invalid"                 => "この画像は使えません。別の画像を選んでください。"
    case "network"                      => "通信できませんでした。接続を確認して、もう一度お試しください。"
    case _                              => "処理できませんでした。ページを再読み込みしてやり直してください。"
  }

  /**
    * 指定した認証方式の表示名を返します
    *
    * @param method APIが返す認証手段
    * @return 表示名
    */
  def method(method: String): String = method match {
    case "client_id" => "認証のみ"
    case "email"     => "メールアドレスで登録"
    case "oauth"     => "外部アカウントで登録"
    case _           => "未認証"
  }

  /**
    * 指定した専ブラトークン状態の表示名を返します
    *
    * @param state 状態
    * @return 表示名
    */
  def tokenState(state: ClientTokenState): String = state match {
    case ClientTokenState.Unused  => "未使用"
    case ClientTokenState.Linked  => "連携済み"
    case ClientTokenState.Expired => "期限切れ"
    case ClientTokenState.Revoked => "失効"
  }

  /**
    * 入力欄で受け付けるユーザーIDの形
    *
    * サーバーの Username と同じ条件（大文字は小文字にそろえる）
    */
  private val UsernamePattern = "[a-z0-9_]{3,16}"

  /**
    * ユーザーIDの形式をチェックします
    *
    * 最終的な判定はサーバーが行う
    *
    * @param value 入力
    * @return 入力エラーの文言
    */
  def usernameProblem(value: String): Option[String] =
    Option.when(!value.toLowerCase.matches(UsernamePattern))(message(AuthError("username_invalid")))

  /**
    * クライアント側でメールアドレスの形式をチェックします
    *
    * サーバー側でも同じ規則で検証する
    *
    * @param value 入力
    * @return 入力エラーの文言
    */
  def emailProblem(value: String): Option[String] =
    Option.when(EmailAddress.parse(value).isEmpty)(message(AuthError("email_invalid")))

  /**
    * 確認コード入力を半角数字のみにフィルタします
    *
    * 全角数字は半角にし、数字以外は取り除く
    *
    * @param value 入力
    * @return 半角の数字だけの文字列
    */
  def normalizeCode(value: String): String =
    value.map(c => if (c >= '０' && c <= '９') (c - '０' + '0').toChar else c).filter(c => c >= '0' && c <= '9')
}
