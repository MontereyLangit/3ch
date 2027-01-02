package io._3ch.ch3.handler.auth

import io._3ch.ch3.middleware.AuthRequest
import io._3ch.ch3.middleware.SessionCookie
import io._3ch.ch3.model.auth.DeviceReport
import io._3ch.ch3.util.Responses
import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.model.auth.{AccountIcon, AuthContext, AuthRejection, AuthTrust, DeviceObservation, OAuthPurpose}
import io._3ch.ch3.service.auth.*
import io._3ch.ch3.service.auth.SessionService.Resolution
import io._3ch.ch3.common.model.auth.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 認証とアカウント設定のAPIハンドラ
  */
object AuthHandler {
  import AuthRequest.{json, rejected, submit, view}

  /** プロバイダに移動してから戻るまで使うCookie名 */
  private val OAuthCookie = "ch3_oauth"

  /** アイコンの要求の本文の最大の文字数。画像はbase64なので、元の4/3倍になる */
  private val MaxIconBody = AccountIcon.MaxLength * 4 / 3 + 1024

  /** 戻り先のパスの最大の文字数 */
  private val MaxReturnLength = 512

  /**
    * 今のセッションの状態
    *
    * 認証画面とヘッダーの表示に使う状態と、使える認証手段を返します
    * セッションがなくても200
    * 認証を使えない環境では enabled=false だけを返す
    * 期限が近づいたセッションは延長し、Cookieを出し直す
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 状態 | 失敗 -> エラー)
    */
  @route("auth/api/session/index")
  @JSExportTopLevel("authSessionHandler", "server")
  def session(c: HonoContextFacade): js.Promise[Response] = view(c, json(js.Dynamic.literal(enabled = false))) { request =>
    val (restricted, context) = request.resolution match {
      case Resolution.Anonymous(_)        => (false, None)
      case Resolution.Restricted(context) => (true, Some(context))
      case Resolution.Active(context)     => (false, Some(context))
    }
    request.current.fold(Future.successful(Option.empty[Long]))(SessionService.renew(request.base.sessions).run).map { renewed =>
      val cookie = for {
        expiry <- renewed
        value <- SessionCookie.read(request.request)
        cookie <- SessionCookie.issue(request.request.url, value, expiry, request.base.sessions.nowMillis())
      } yield cookie
      json(
        AuthState(
          isEnabled = true,
          isRestricted = restricted,
          account = context.map(describe),
          turnstileSiteKey = c.env.TURNSTILE_SITE_KEY.getOrElse(""),
          canUseEmail = request.web.email.sendMail.nonEmpty,
          providers = request.web.oauth.providers.map(provider => OAuthProviderView(provider.key, provider.name)).toList
        ).toJson,
        cookie.toList
      )
    }
  }

  /**
    * Client-ID認証
    *
    * Turnstileと端末情報を確かめ、セッションを発行します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> アカウントの状態 | 失敗 -> エラー)
    */
  @route("auth/api/client-id/index", "POST")
  @JSExportTopLevel("authClientIdHandler", "server")
  def authenticateClientId(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readClientId(device(request))
    ClientIdService.authenticate(request.web.clientId).run(
      ClientIdService.Input(payload.turnstileToken, payload.device, request.client, request.current)
    ).map(_.fold(rejected, signedIn(request, _)))
  }

  /**
    * メールでの登録の確認コードの送信
    *
    * 確認コードを送り、確認に使う値を返します
    * 登録済みのメールアドレスでも同じ応答になる
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 確認に使う値 | 失敗 -> エラー)
    */
  @route("auth/api/email/register/index", "POST")
  @JSExportTopLevel("authEmailRegisterHandler", "server")
  def requestEmailRegister(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readRegister(device(request))
    EmailAuthService.requestRegister(request.web.email).run(EmailAuthService.RegisterInput(
      payload.username,
      payload.email,
      payload.turnstileToken,
      payload.device,
      request.client,
      request.current
    )).map(codeRequested)
  }

  /**
    * ログインの確認コードの送信
    *
    * 確認に使う値を返します
    * 確認コードはユーザー名とメールアドレスが一致したときだけ送り、一致しなくても同じ応答になる
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 確認に使う値 | 失敗 -> エラー)
    */
  @route("auth/api/email/login/index", "POST")
  @JSExportTopLevel("authEmailLoginHandler", "server")
  def requestEmailLogin(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readLogin()
    EmailAuthService.requestLogin(request.web.email).run(
      EmailAuthService.LoginInput(payload.username, payload.email, payload.turnstileToken, request.client)
    ).map(codeRequested)
  }

  /**
    * メールアドレスの変更の確認コードの送信
    *
    * 新しいメールアドレスに確認コードを送り、確認に使う値を返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 確認に使う値 | 失敗 -> エラー)
    */
  @route("auth/api/email/change/index", "POST")
  @JSExportTopLevel("authEmailChangeHandler", "server")
  def requestEmailChange(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readChangeEmail()
    EmailAuthService.requestChange(request.web.email).run(
      EmailAuthService.ChangeInput(payload.email, request.client, request.current)
    ).map(codeRequested)
  }

  /**
    * 確認コードの確認
    *
    * 登録、ログイン、メールアドレスの変更を終え、セッションを発行します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> アカウントの状態 | 失敗 -> エラー)
    */
  @route("auth/api/email/verify/index", "POST")
  @JSExportTopLevel("authEmailVerifyHandler", "server")
  def verifyEmail(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readVerify()
    EmailAuthService.verify(request.web.email).run(
      EmailAuthService.VerifyInput(payload.handle, payload.code, request.client, request.current)
    ).map(_.fold(rejected, signedIn(request, _)))
  }

  /**
    * ユーザー名の決定
    *
    * OAuthだけで登録したアカウントのユーザー名を、一度だけ決めます
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 決めたユーザー名 | 失敗 -> エラー)
    */
  @route("auth/api/username/index", "POST")
  @JSExportTopLevel("authUsernameHandler", "server")
  def chooseUsername(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    val payload = request.payload.readUsername()
    AccountService.chooseUsername(request.web.account).run(AccountService.UsernameInput(context, payload.username))
      .map(_.fold(rejected, username => json(js.Dynamic.literal(username = username))))
  }

  /**
    * 今のアイコン
    *
    * 設定していなければ、pathを付けずに返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> アイコンのパス | 失敗 -> エラー)
    */
  @route("auth/api/icon/index")
  @JSExportTopLevel("authIconHandler", "server")
  def icon(c: HonoContextFacade): js.Promise[Response] = signedInView(c) { (request, context) =>
    AccountIconService.findPath(request.web.icons).run(context.accountId)
      .map(path => json(js.Dynamic.literal(path = path.orUndefined)))
  }

  /**
    * アイコンの変更
    *
    * base64のPNGを受け取り、公開するパスを返します
    * 正式に登録したアカウントだけが使える
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> アイコンのパス | 失敗 -> エラー)
    */
  @route("auth/api/icon/index", "POST")
  @JSExportTopLevel("authIconChangeHandler", "server")
  def changeIcon(c: HonoContextFacade): js.Promise[Response] = submit(c, maxLength = MaxIconBody)(requireAuthenticated {
    (request, context) =>
      val payload = request.payload.readIcon()
      AccountIconService.change(request.web.icons).run(AccountIconService.ChangeInput(context, payload.image))
        .map(_.fold(rejected, path => json(js.Dynamic.literal(path = path))))
  })

  /**
    * アイコンの削除
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 空のオブジェクト | 失敗 -> エラー)
    */
  @route("auth/api/icon/remove/index", "POST")
  @JSExportTopLevel("authIconRemoveHandler", "server")
  def removeIcon(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    AccountIconService.remove(request.web.icons).run(context.accountId).map(_ => json(js.Dynamic.literal()))
  }

  /**
    * ログアウト
    *
    * 今のセッションを失効させ、Cookieを消します
    * all がtrueなら、全セッションと全専ブラトークンを失効させる
    * セッションがなくても200
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 空のオブジェクト | 失敗 -> エラー)
    */
  @route("auth/api/logout/index", "POST")
  @JSExportTopLevel("authLogoutHandler", "server")
  def logout(c: HonoContextFacade): js.Promise[Response] = submit(c, allowRestricted = true) { request =>
    val context = request.resolution match {
      case Resolution.Anonymous(_)        => None
      case Resolution.Restricted(context) => Some(context)
      case Resolution.Active(context)     => Some(context)
    }
    val sessions = request.base.sessions
    context.fold(Future.unit) { context =>
      val payload = request.payload.readLogout()
      if (payload.all)
        SessionService.revokeAll(sessions).run(SessionService.RevokeAllInput(context.accountId, None, request.client)).map(_ => ())
      else
        SessionService.revoke(sessions).run(SessionService.RevokeInput(context.accountId, context.session.id, request.client)).map(_ => ())
    }.map(_ => json(js.Dynamic.literal(), SessionCookie.clear(request.request.url).toList))
  }

  /**
    * セッション一覧
    *
    * 有効なセッションを新しい順に、同時セッション数の上限と一緒に返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> セッションの一覧 | 失敗 -> エラー)
    */
  @route("auth/api/sessions/index")
  @JSExportTopLevel("authSessionsHandler", "server")
  def listSessions(c: HonoContextFacade): js.Promise[Response] = signedInView(c) { (request, context) =>
    SessionService.list(request.base.sessions).run(context.accountId).map { sessions =>
      json(SessionList(
        sessions = sessions.map { session =>
          SessionView(
            id = session.id,
            isClient = session.`type` == io._3ch.ch3.model.entity.SessionType.Client,
            userAgent = session.userAgent.getOrElse(""),
            createdAt = session.createdAt.toDouble,
            expiresAt = session.expiresAt.toDouble,
            lastPosted = session.lastPosted.map(_.toDouble),
            isCurrent = session.id == context.session.id
          )
        }.toList,
        limit = context.profile.account.sessionLimit
      ).toJson)
    }
  }

  /**
    * セッションの失効
    *
    * 指定したセッションを、紐づく専ブラトークンと一緒に失効させます
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 失効させたか | 失敗 -> エラー)
    */
  @route("auth/api/sessions/revoke/index", "POST")
  @JSExportTopLevel("authSessionRevokeHandler", "server")
  def revokeSession(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    val id = request.payload.readTarget().id
    SessionService.revoke(request.base.sessions).run(SessionService.RevokeInput(context.accountId, id, request.client)).map { revoked =>
      val cookie = Option.when(revoked && id == context.session.id)(SessionCookie.clear(request.request.url)).flatten
      json(js.Dynamic.literal(revoked = revoked), cookie.toList)
    }
  }

  /**
    * 専ブラトークン一覧
    *
    * トークンを状態と一緒に新しい順に返します
    * 失効済みと期限切れのトークンも、保存されている間は含める
    * 平文は含めない
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> トークンの一覧 | 失敗 -> エラー)
    */
  @route("auth/api/client-tokens/index")
  @JSExportTopLevel("authClientTokensHandler", "server")
  def listClientTokens(c: HonoContextFacade): js.Promise[Response] = signedInView(c) { (request, context) =>
    ClientTokenService.list(request.base.clientTokens).run(context.accountId).map { tokens =>
      val account = context.profile.account
      json(TokenList(
        tokens = tokens.map { (token, state) =>
          TokenView(
            id = token.id,
            state = state,
            createdAt = token.createdAt.toDouble,
            expiresAt = token.expiresAt.toDouble,
            usedAt = token.boundAt.map(_.toDouble),
            userAgent = token.userAgent.getOrElse("")
          )
        }.toList,
        limit = account.clientTokenLimit,
        perUserAgentLimit = account.clientTokenPerUaLimit
      ).toJson)
    }
  }

  /**
    * 専ブラトークンの発行
    *
    * Turnstileを確かめて発行し、平文を一度だけ返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 発行したトークン | 失敗 -> エラー)
    */
  @route("auth/api/client-tokens/index", "POST")
  @JSExportTopLevel("authClientTokenIssueHandler", "server")
  def issueClientToken(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    val payload = request.payload.readClientToken()
    AccountService.issueClientToken(request.web.account).run(
      AccountService.ClientTokenInput(context, payload.turnstileToken, request.client)
    ).map(_.fold(
      rejected,
      issued =>
        json(IssuedToken(issued.token.id, issued.credential.value, issued.token.expiresAt.toDouble).toJson)
    ))
  }

  /**
    * 専ブラトークンの失効
    *
    * 指定したトークンを、紐づくセッションと一緒に失効させます
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 失効させたか | 失敗 -> エラー)
    */
  @route("auth/api/client-tokens/revoke/index", "POST")
  @JSExportTopLevel("authClientTokenRevokeHandler", "server")
  def revokeClientToken(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    val payload = request.payload.readTarget()
    ClientTokenService.revoke(request.base.clientTokens).run(
      ClientTokenService.RevokeInput(context.accountId, payload.id, request.client)
    ).map(revoked => json(js.Dynamic.literal(revoked = revoked)))
  }

  /**
    * 連携中の外部アカウント一覧
    *
    * 連携を追加した順に返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 連携の一覧 | 失敗 -> エラー)
    */
  @route("auth/api/identities/index")
  @JSExportTopLevel("authIdentitiesHandler", "server")
  def listIdentities(c: HonoContextFacade): js.Promise[Response] = signedInView(c) { (request, context) =>
    OAuthService.list(request.web.oauth).run(context.accountId).map { identities =>
      json(js.Dynamic.literal(identities = identities.map { identity =>
        IdentityView(
          id = identity.id,
          provider = identity.oauthProvidersId,
          username = identity.preferredUsername.getOrElse(""),
          createdAt = identity.createdAt.toDouble
        ).toJson
      }.toJSArray))
    }
  }

  /**
    * 外部アカウントの連携の解除
    *
    * 最後の認証手段でなければ、指定した連携を解除します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 空のオブジェクト | 失敗 -> エラー)
    */
  @route("auth/api/identities/unlink/index", "POST")
  @JSExportTopLevel("authIdentityUnlinkHandler", "server")
  def unlinkIdentity(c: HonoContextFacade): js.Promise[Response] = signedInOnly(c) { (request, context) =>
    val payload = request.payload.readTarget()
    OAuthService.unlink(request.web.oauth).run(OAuthService.UnlinkInput(context.accountId, payload.id))
      .map(_.fold(rejected, _ => json(js.Dynamic.literal())))
  }

  /**
    * OAuthの開始
    *
    * 移動先のURLを返します
    * 端末情報は受け取らない
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 移動先のURL | 失敗 -> エラー)
    */
  @route("auth/api/oauth/start/index", "POST")
  @JSExportTopLevel("authOAuthStartHandler", "server")
  def startOAuth(c: HonoContextFacade): js.Promise[Response] = submit(c) { request =>
    val payload = request.payload.readOAuth()
    val provider = payload.provider
    val purpose = if (payload.link) OAuthPurpose.Link else OAuthPurpose.SignIn
    OAuthService.start(request.web.oauth).run(OAuthService.StartInput(
      provider,
      purpose,
      safePath(payload.returnPath),
      callbackUrl(request.url, provider),
      request.client,
      request.current
    )).map(_.fold(rejected, started => json(js.Dynamic.literal(url = started.url), oauthCookie(request, started.attempt, 600).toList)))
  }

  /**
    * OAuthの戻り先
    *
    * 外部アカウントを確かめ、セッションを発行して元の画面に戻します
    * 認証を拒否した場合も元の画面に戻し、URLの # の後に auth_error で理由を付ける
    * 認証を使えない環境か、ストレージの失敗 -> 503
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 元の画面へのリダイレクト | 失敗 -> 元の画面へのリダイレクトかエラー)
    */
  @route("auth/oauth/[provider]/callback/index")
  @JSExportTopLevel("authOAuthCallbackHandler", "server")
  def completeOAuth(c: HonoContextFacade): js.Promise[Response] = view(c) { request =>
    val provider = c.req.param("provider").getOrElse("")
    val params = Seq("code", "state").flatMap(name => c.req.query(name).toOption.map(name -> _).toList).toMap
    val result = request.resolution match {
      case Resolution.Restricted(_) => Future.successful(Left(OAuthService.Failed(AuthRejection.AccountUnavailable, "/")))
      case _                        => OAuthService.complete(request.web.oauth).run(OAuthService.CallbackInput(
          provider,
          params,
          SessionCookie.value(request.request, OAuthCookie),
          callbackUrl(request.url, provider),
          request.client,
          request.current
        ))
    }
    val cleared = oauthCookie(request, "", 0).toList
    result.map {
      case Left(failed)     => redirect(s"${failed.returnPath}#auth_error=${failed.rejection.code}", cleared)
      case Right(completed) =>
        val suggestion = completed.suggestedUsername.fold("")(name => s"&username=${js.URIUtils.encodeURIComponent(name)}")
        redirect(s"${completed.returnPath}#auth=ok$suggestion", cleared ++ sessionCookie(request, completed.issued).toList)
    }
  }

  /**
    * OAuthのクライアント情報
    *
    * Misskeyが同意画面を出す前に読む、名前と戻り先の一覧のページを返します
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> クライアント情報のページ | 失敗 -> エラー)
    */
  @route("auth/oauth/client/index")
  @JSExportTopLevel("authOAuthClientHandler", "server")
  def oauthClient(c: HonoContextFacade): js.Promise[Response] = view(c) { request =>
    val url = s"${request.url.origin}/auth/oauth/client/"
    val response = Responses.response(
      s"""<!DOCTYPE html><html lang="ja"><head><meta charset="UTF-8"><title>３ちゃんねる</title></head>
         |<body><div class="h-app"><a class="u-url p-name" href="$url">３ちゃんねる</a></div></body></html>""".stripMargin,
      200,
      js.Dictionary("Content-Type" -> "text/html; charset=UTF-8")
    )
    request.web.oauth.providers.foreach { provider =>
      response.headers.append("Link", s"""<${callbackUrl(request.url, provider.key)}>; rel="redirect_uri"""")
    }
    Future.successful(response)
  }

  private def signedInOnly(c: HonoContextFacade)(f: (AuthRequest, AuthContext) => Future[Response]): js.Promise[Response] =
    submit(c)(requireAuthenticated(f))

  private def signedInView(c: HonoContextFacade)(f: (AuthRequest, AuthContext) => Future[Response]): js.Promise[Response] =
    view(c)(requireAuthenticated(f))

  /**
    * 認証済みのWebのセッションだけを通します
    *
    * それ以外は401
    *
    * @param f 認証済みのセッションでの処理
    * @param request 認証のAPIの要求
    * @return 処理の応答
    */
  private def requireAuthenticated(f: (AuthRequest, AuthContext) => Future[Response])(request: AuthRequest): Future[Response] =
    request.current.filter(_.isAuthenticated)
      .fold(Future.successful(rejected(AuthRejection.SignInRequired)))(f(request, _))

  private def device(request: AuthRequest): Option[DeviceObservation] =
    request.body.child("device").flatMap(DeviceReport.read(_, name => Option(request.request.headers.get(name)).getOrElse("")))

  private def codeRequested(result: Either[AuthRejection, String]): Response =
    result.fold(rejected, handle => json(js.Dynamic.literal(handle = handle)))

  private def signedIn(request: AuthRequest, issued: SessionService.Issued): Response =
    json(js.Dynamic.literal(account = describe(issued.context).toJson), sessionCookie(request, issued).toList)

  private def sessionCookie(request: AuthRequest, issued: SessionService.Issued): Option[String] =
    SessionCookie.issue(
      request.request.url,
      issued.credential.value,
      issued.context.session.expiresAt,
      request.base.sessions.nowMillis()
    )

  private def oauthCookie(request: AuthRequest, value: String, maxAge: Int): Option[String] =
    SessionCookie.attributes(request.request.url).map(attributes => s"$OAuthCookie=$value; Max-Age=$maxAge$attributes")

  private def callbackUrl(url: URL, provider: String): String =
    s"${url.origin}/auth/oauth/${js.URIUtils.encodeURIComponent(provider)}/callback/"

  /**
    * 自サイトのパスだけを戻り先にします
    *
    * 長すぎる場合や別のサイトに移動しうる書き方なら / にする
    *
    * @param path 指定された戻り先
    * @return 戻り先のパス
    */
  private def safePath(path: String): String =
    if (path.length <= MaxReturnLength && path.matches("/(?![/\\\\])[!-~&&[^\\\\#]]*")) path else "/"

  private def redirect(location: String, cookies: Seq[String]): Response = {
    val response = Responses.response(null, 302, js.Dictionary("Location" -> location, "Cache-Control" -> "no-store"))
    cookies.foreach(response.headers.append("Set-Cookie", _))
    response
  }

  /**
    * 本人に見せるアカウントの状態を生成します
    *
    * 内部アカウントIDは含めない
    *
    * @param context 認証の結果
    * @return アカウントの状態
    */
  private def describe(context: AuthContext): AccountView = {
    val account = context.profile.account
    AccountView(
      isAuthenticated = context.isAuthenticated,
      isRegistered = context.isRegistered,
      username = account.username,
      needsUsername = context.isRegistered && account.username.isEmpty,
      hasEmail = context.profile.state.hasEmail,
      method = AuthTrust.strongest(context.profile.state) match { case (method, _) => method.code },
      lv = context.lv,
      isStaff = context.profile.isActive && context.profile.roles.nonEmpty
    )
  }
}
