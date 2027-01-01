package io._3ch.bbsclient.account

import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

/**
  * 認証用API呼び出し処理
  *
  * 通信の失敗もFutureの失敗にせず、[[AuthError.Network]] で返す
  */
private[bbsclient] object AuthApi {

  /**
    * APIの応答
    *
    * 失敗は理由（[[AuthError]]）を Left で返す
    */
  type Reply[A] = Future[Either[AuthError, A]]

  /** セッションが変わったことを伝えるイベント名 */
  val ChangedEvent = "3ch:auth-changed"

  /**
    * 現在のセッションの認証状態を取得します
    *
    * @return 認証状態
    */
  def fetchSession(): Reply[AuthState] = send("session/", None)(json =>
    Some(AuthState(
      isEnabled = json.boolean("enabled"),
      isRestricted = json.text("status") == "restricted",
      account = json.child("account").map(account),
      turnstileSiteKey = json.text("turnstileSiteKey"),
      canUseEmail = json.boolean("email"),
      providers = json.list("providers").map(item => OAuthProviderView(item.text("key"), item.text("name")))
    ))
  )

  /**
    * Client-IDでの認証を行います
    *
    * @param turnstile Turnstileトークン
    * @param device 端末情報
    * @return アカウント
    */
  def authenticateClientId(turnstile: String, device: js.Object): Reply[AccountView] =
    signIn("client-id/", js.Dynamic.literal(turnstileToken = turnstile, device = device))

  /**
    * メールアドレス登録用の確認コードを要求します
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstile Turnstileトークン
    * @param device 端末情報
    * @return 確認コード検証用のハンドル
    */
  def requestRegister(username: String, email: String, turnstile: String, device: js.Object): Reply[String] =
    requestCode("email/register/", js.Dynamic.literal(username = username, email = email, turnstileToken = turnstile, device = device))

  /**
    * ログイン用の確認コードを要求します
    *
    * @param username ユーザー名
    * @param email メールアドレス
    * @param turnstile Turnstileトークン
    * @return 確認コード検証用のハンドル
    */
  def requestLogin(username: String, email: String, turnstile: String): Reply[String] =
    requestCode("email/login/", js.Dynamic.literal(username = username, email = email, turnstileToken = turnstile))

  /**
    * メールアドレスの追加か変更の確認コードを要求します
    *
    * @param email 新しいメールアドレス
    * @return 確認コード検証用のハンドル
    */
  def requestEmailChange(email: String): Reply[String] = requestCode("email/change/", js.Dynamic.literal(email = email))

  /**
    * メール認証の確認コードを検証します
    *
    * @param handle 確認コードの要求で受け取った値
    * @param code 確認コード
    * @return アカウント
    */
  def verifyEmail(handle: String, code: String): Reply[AccountView] =
    signIn("email/verify/", js.Dynamic.literal(handle = handle, code = code))

  /**
    * usernameを設定します
    *
    * @param username ユーザー名
    * @return 新しいユーザー名
    */
  def chooseUsername(username: String): Reply[String] =
    send("username/", Some(js.Dynamic.literal(username = username)))(json => json.find("username")).map(announce)

  /**
    * アイコンのパスを取得します
    *
    * @return アイコンのパス
    */
  def fetchIcon(): Reply[Option[String]] = send("icon/", None)(json => Some(json.find("path")))

  /**
    * アイコンを変更します
    *
    * @param file 画像ファイル
    * @return アイコンのパス
    */
  def changeIcon(file: dom.File): Reply[String] = IconFile.encodePng(file).flatMap(
    _.fold(Future.successful(Left(AuthError("icon_invalid"))))(image =>
      send("icon/", Some(js.Dynamic.literal(image = image)))(_.find("path"))
    )
  )

  /**
    * アイコンを削除します
    *
    * @return 完了
    */
  def removeIcon(): Reply[Unit] = send("icon/remove/", Some(js.Dynamic.literal()))(_ => Some(()))

  /**
    * OAuth認証を開始します
    *
    * 端末情報は送らない
    *
    * @param provider プロバイダの識別名
    * @param returnPath 戻るパス
    * @param isLink 現在のアカウントへの連携フラグ
    * @return 移動先のURL
    */
  def startOAuth(provider: String, returnPath: String, isLink: Boolean): Reply[String] =
    send("oauth/start/", Some(js.Dynamic.literal(provider = provider, returnPath = returnPath, link = isLink)))(json =>
      json.find("url").filter(url => url.startsWith("https://"))
    )

  /**
    * ログアウトします
    *
    * @param all 全端末からログアウトするか
    * @return 完了
    */
  def logout(all: Boolean): Reply[Unit] = send("logout/", Some(js.Dynamic.literal(all = all)))(_ => Some(())).map(announce)

  /**
    * ログイン中のセッションを取得します
    *
    * @return セッション一覧
    */
  def listSessions(): Reply[SessionList] = send("sessions/", None)(json =>
    Some(SessionList(
      json.list("sessions").map(item =>
        SessionView(
          item.text("id"),
          item.text("kind") == "client",
          item.text("userAgent"),
          item.number("createdAt"),
          item.number("expiresAt"),
          item.findNumber("lastPosted"),
          item.boolean("current")
        )
      ),
      json.number("limit").toInt
    ))
  )

  /**
    * セッションを失効させます
    *
    * @param id セッションID
    * @param isCurrent 今のセッションか
    * @return 完了
    */
  def revokeSession(id: String, isCurrent: Boolean): Reply[Unit] =
    send("sessions/revoke/", Some(js.Dynamic.literal(id = id)))(_ => Some(())).map(reply => if (isCurrent) announce(reply) else reply)

  /**
    * 発行済みの専ブラトークンを取得します
    *
    * @return 専ブラ連携トークン一覧
    */
  def listTokens(): Reply[TokenList] = send("client-tokens/", None)(json =>
    Some(TokenList(
      json.list("tokens").flatMap(item =>
        tokenState(item.text("state")).map(state =>
          TokenView(
            item.text("id"),
            state,
            item.text("userAgent"),
            item.number("createdAt"),
            item.number("expiresAt"),
            item.findNumber("usedAt")
          )
        ).toList
      ),
      json.number("limit").toInt,
      json.number("perUserAgentLimit").toInt
    ))
  )

  /**
    * 専ブラトークンを発行します
    *
    * @param turnstile Turnstileトークン
    * @return 発行したトークン
    */
  def issueToken(turnstile: String): Reply[IssuedToken] =
    send("client-tokens/", Some(js.Dynamic.literal(turnstileToken = turnstile)))(json =>
      json.find("token").map(IssuedToken(json.text("id"), _, json.number("expiresAt")))
    )

  /**
    * 専ブラトークンを失効させます
    *
    * @param id トークンID
    * @return 完了
    */
  def revokeToken(id: String): Reply[Unit] = send("client-tokens/revoke/", Some(js.Dynamic.literal(id = id)))(_ => Some(()))

  /**
    * 連携中の外部アカウントを取得します
    *
    * @return 外部アカウント一覧
    */
  def listIdentities(): Reply[List[IdentityView]] = send("identities/", None)(json =>
    Some(json.list("identities").map(item =>
      IdentityView(item.text("id"), item.text("provider"), item.text("username"), item.number("createdAt"))
    ))
  )

  /**
    * 外部アカウントの連携を解除します
    *
    * @param id 連携ID
    * @return 完了
    */
  def unlinkIdentity(id: String): Reply[Unit] =
    send("identities/unlink/", Some(js.Dynamic.literal(id = id)))(_ => Some(())).map(announce)

  private def account(json: ResponseJson): AccountView = AccountView(
    isAuthenticated = json.boolean("authenticated"),
    isRegistered = json.boolean("registered"),
    username = json.find("username"),
    needsUsername = json.boolean("needsUsername"),
    hasEmail = json.boolean("hasEmail"),
    method = json.text("method"),
    lv = json.number("lv").toInt,
    isStaff = json.boolean("staff")
  )

  private def tokenState(code: String): Option[TokenState] = code match {
    case "unused"  => Some(TokenState.Unused)
    case "linked"  => Some(TokenState.Linked)
    case "expired" => Some(TokenState.Expired)
    case "revoked" => Some(TokenState.Revoked)
    case _         => None
  }

  private def signIn(path: String, body: js.Object): Reply[AccountView] =
    send(path, Some(body))(_.child("account").map(account)).map(announce)

  private def requestCode(path: String, body: js.Object): Reply[String] = send(path, Some(body))(_.find("handle"))

  /**
    * APIの成功時にセッション変更を通知します
    *
    * @param reply 応答
    * @return 受け取った応答
    */
  private def announce[A](reply: Either[AuthError, A]): Either[AuthError, A] = {
    if (reply.isRight) dom.window.dispatchEvent(new dom.Event(ChangedEvent))
    reply
  }

  /**
    * APIリクエストを送信して応答を返します
    *
    * path の末尾の / が無いと、リダイレクトでPOSTがGETになる
    * body が None ならGET
    *
    * @param path /auth/api/ の後のパス
    * @param body POSTの本文
    * @param decode 応答の読み取り
    * @return 応答
    */
  private def send[A](path: String, body: Option[js.Object])(decode: ResponseJson => Option[A]): Reply[A] = Future.delegate {
    val init = new dom.RequestInit {}
    init.credentials = dom.RequestCredentials.`same-origin`
    init.cache = dom.RequestCache.`no-store`
    body.foreach { value =>
      init.method = dom.HttpMethod.POST
      init.headers = js.Dictionary("Content-Type" -> "application/json")
      init.body = js.JSON.stringify(value)
    }
    for {
      response <- dom.fetch(s"/auth/api/$path", init).toFuture
      raw <- response.text().toFuture
    } yield {
      val json = ResponseJson.parse(raw)
      if (response.ok) json.flatMap(decode).toRight(AuthError.InvalidResponse)
      else Left(json.flatMap(_.find("error")).fold(AuthError.InvalidResponse)(AuthError(_)))
    }
  }.recover { case NonFatal(_) => Left(AuthError.Network) }
}
