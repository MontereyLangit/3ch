package io._3ch.ch3.common.model.auth

import io._3ch.ch3.common.model.JsonObject

import scala.scalajs.js

/**
  * 認証APIのリクエスト本文
  *
  * 公開フィールド名はJSONのキーと一致する
  * 端末情報はクライアントでは送信用の値、サーバーでは検証後の値を使う
  */
object AuthPayload {

  /**
    * Client-ID認証
    *
    * @param turnstileToken Turnstileトークン
    * @param device 端末情報
    */
  final class ClientId[D](val turnstileToken: String, val device: D) extends js.Object

  /**
    * メールアドレスでの登録
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstileToken Turnstileトークン
    * @param device 端末情報
    */
  final class Register[D](val username: String, val email: String, val turnstileToken: String, val device: D) extends js.Object

  /**
    * メール認証でのログイン
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstileToken Turnstileトークン
    */
  final class Login(val username: String, val email: String, val turnstileToken: String) extends js.Object

  /**
    * メールアドレスの変更
    *
    * @param email メールアドレス
    */
  final class ChangeEmail(val email: String) extends js.Object

  /**
    * メール認証の確認
    *
    * @param handle 確認コードの要求で受け取った値
    * @param code 確認コード
    */
  final class Verify(val handle: String, val code: String) extends js.Object

  /**
    * ユーザー名の設定
    *
    * @param username ユーザー名
    */
  final class Username(val username: String) extends js.Object

  /**
    * アイコンの変更
    *
    * @param image アイコン画像
    */
  final class Icon(val image: String) extends js.Object

  /**
    * 外部アカウント認証
    *
    * @param provider プロバイダの識別名
    * @param returnPath 認証後の移動先
    * @param link 外部アカウントを連携するか
    */
  final class OAuth(val provider: String, val returnPath: String, val link: Boolean) extends js.Object

  /**
    * ログアウト
    *
    * @param all 全端末からログアウトするか
    */
  final class Logout(val all: Boolean) extends js.Object

  /**
    * セッション・専ブラトークンの失効または外部連携の解除
    *
    * @param id 操作対象のID
    */
  final class Target(val id: String) extends js.Object

  /**
    * 専ブラ連携トークンの発行
    *
    * @param turnstileToken Turnstileトークン
    */
  final class ClientToken(val turnstileToken: String) extends js.Object

  /**
    * 認証APIのリクエスト本文の読み取り
    *
    * 型が異なる項目と未指定の項目は空文字列またはfalseとして扱う
    * 端末情報の検証はリクエストヘッダーを参照するサーバー側で行う
    *
    * @param body JSONの本文
    */
  final class Reader(body: JsonObject) {
    private def text(name: String): String = body.text(name).getOrElse("")

    /**
      * Client-ID認証リクエストを読み取ります
      *
      * @param device 検証済みの端末情報
      * @return リクエスト本文
      */
    def readClientId[D](device: D): ClientId[D] = new ClientId(text("turnstileToken"), device)

    /**
      * メール登録リクエストを読み取ります
      *
      * @param device 検証済みの端末情報
      * @return リクエスト本文
      */
    def readRegister[D](device: D): Register[D] = new Register(text("username"), text("email"), text("turnstileToken"), device)

    /**
      * メールログインリクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readLogin(): Login = new Login(text("username"), text("email"), text("turnstileToken"))

    /**
      * メールアドレスの変更リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readChangeEmail(): ChangeEmail = new ChangeEmail(text("email"))

    /**
      * メール認証の確認リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readVerify(): Verify = new Verify(text("handle"), text("code"))

    /**
      * ユーザー名の設定リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readUsername(): Username = new Username(text("username"))

    /**
      * アイコンの変更リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readIcon(): Icon = new Icon(text("image"))

    /**
      * ログアウトリクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readLogout(): Logout = new Logout(body.boolean("all").contains(true))

    /**
      * セッション・専ブラトークンの失効または外部連携の解除リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readTarget(): Target = new Target(text("id"))

    /**
      * 専ブラ連携トークンの発行リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readClientToken(): ClientToken = new ClientToken(text("turnstileToken"))

    /**
      * 外部アカウント認証リクエストを読み取ります
      *
      * @return リクエスト本文
      */
    def readOAuth(): OAuth = new OAuth(text("provider"), text("returnPath"), body.boolean("link").contains(true))
  }
}
