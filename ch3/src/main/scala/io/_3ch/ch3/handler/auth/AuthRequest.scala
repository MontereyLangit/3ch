package io._3ch.ch3.handler.auth

import io._3ch.ch3.di.AuthDependencies
import io._3ch.ch3.di.WebAuthDependencies
import io._3ch.ch3.util.{RequestOrigin, Responses, SessionCookie}
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Request, Response, URL}
import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.common.model.auth.AuthPayload
import io._3ch.ch3.model.auth.{AuthClient, AuthContext, AuthRejection}
import io._3ch.ch3.model.entity.SessionType
import io._3ch.ch3.service.auth.SessionService
import io._3ch.ch3.service.auth.SessionService.Resolution

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/**
  * 認証のAPIへの要求
  *
  * @param request リクエスト
  * @param url 要求のURL
  * @param body 本文のJSON（GETでは空のオブジェクト）
  * @param client 要求元
  * @param resolution 今のセッション
  * @param base 投稿と共通の依存
  * @param web 認証画面のAPIの依存
  */
private[ch3] final case class AuthRequest(
    request: Request,
    url: URL,
    body: JsonObject,
    client: AuthClient,
    resolution: Resolution,
    base: AuthDependencies,
    web: WebAuthDependencies
) {

  /**
    * 利用できるWebのセッションを返します
    *
    * 専ブラのCookieが漏れてもアカウントを操作できないように、専ブラのセッションは含めない
    *
    * @return Webのセッション
    */
  def current: Option[AuthContext] = resolution match {
    case Resolution.Active(context) if context.sessionType == SessionType.Web => Some(context)
    case _                                                                    => None
  }

  /** 認証APIのリクエスト本文の読み取り */
  lazy val payload: AuthPayload.Reader = new AuthPayload.Reader(body)
}

/**
  * 認証のAPIの受付と応答
  */
private[ch3] object AuthRequest {

  /** 本文の最大の文字数 */
  private val MaxBodyLength = 32768

  /**
    * 状態を変える要求を受け付けます
    *
    * 自サイトの画面以外からの要求 -> 403
    * 本文が長すぎるか、JSONのオブジェクトでない -> 400
    * allowRestricted でないのに停止中のアカウントのセッション -> 403
    * 認証を使えない環境か、Cookieを発行できないHTTPの要求 -> 503
    * ストレージの失敗 -> 503
    *
    * @param c リクエストコンテキスト
    * @param allowRestricted 停止中のアカウントのセッションでも受け付けるか
    * @param maxLength 本文の最大の文字数
    * @param f 要求の処理
    * @return Promise(成功 -> 処理の応答 | 失敗 -> エラー)
    */
  def submit(
      c: HonoContextFacade,
      allowRestricted: Boolean = false,
      maxLength: Int = MaxBodyLength
  )(f: AuthRequest => Future[Response]): js.Promise[Response] = {
    val request = c.request
    val url = new URL(request.url)
    guarded {
      if (!RequestOrigin.isSame(request)) Future.successful(error(403, "origin_mismatch"))
      else if (SessionCookie.attributes(request.url).isEmpty) Future.successful(rejected(AuthRejection.Unavailable))
      else request.text().toFuture.flatMap { text =>
        Some(text).filter(_.length <= maxLength).flatMap(JsonObject.parse).fold(Future.successful(error(400, "invalid_body"))) { body =>
          prepare(c, url, body).flatMap(_.fold(Future.successful(rejected(AuthRejection.Unavailable))) { prepared =>
            prepared.resolution match {
              case Resolution.Restricted(_) if !allowRestricted => Future.successful(rejected(AuthRejection.AccountUnavailable))
              case _                                            => f(prepared)
            }
          })
        }
      }
    }
  }

  /**
    * 読み取りの要求を受け付けます
    *
    * 認証を使えない環境では unavailable の応答を返す
    * ストレージの失敗 -> 503
    *
    * @param c リクエストコンテキスト
    * @param unavailable 認証を使えない環境での応答
    * @param f 要求の処理
    * @return Promise(成功 -> 処理の応答 | 失敗 -> エラー)
    */
  def view(c: HonoContextFacade, unavailable: => Response = rejected(AuthRejection.Unavailable))(
      f: AuthRequest => Future[Response]
  ): js.Promise[Response] =
    guarded(prepare(c, new URL(c.request.url), JsonObject.empty).flatMap(_.fold(Future.successful(unavailable))(f)))

  /**
    * JSONの応答を作ります
    *
    * @param body 本文
    * @param cookies Set-Cookieの値
    * @param status HTTPステータス
    * @return 応答
    */
  def json(body: js.Object, cookies: Seq[String] = Nil, status: Int = 200): Response = {
    val response = Responses.response(
      js.JSON.stringify(body),
      status,
      js.Dictionary("Content-Type" -> "application/json; charset=UTF-8", "Cache-Control" -> "no-store", "Vary" -> "Cookie")
    )
    cookies.foreach(response.headers.append("Set-Cookie", _))
    response
  }

  /**
    * 拒否の応答を作ります
    *
    * @param rejection 拒否の理由
    * @return 応答
    */
  def rejected(rejection: AuthRejection): Response = error(status(rejection), rejection.code)

  private def error(status: Int, code: String): Response = json(js.Dynamic.literal(error = code), status = status)

  private def status(rejection: AuthRejection): Int = rejection match {
    case AuthRejection.RateLimited    => 429
    case AuthRejection.Unavailable    => 503
    case AuthRejection.SignInRequired => 401
    case AuthRejection.TurnstileFailed | AuthRejection.DeviceRejected | AuthRejection.AccountUnavailable |
        AuthRejection.DeviceVerificationRequired => 403
    case AuthRejection.AlreadyRegistered | AuthRejection.UsernameTaken | AuthRejection.IdentityTaken | AuthRejection.NotRemovable => 409
    case AuthRejection.UserAgentMissing | AuthRejection.DeviceMissing | AuthRejection.UsernameInvalid | AuthRejection.EmailInvalid |
        AuthRejection.CodeInvalid | AuthRejection.OAuthFailed | AuthRejection.IconInvalid => 400
  }

  private def prepare(c: HonoContextFacade, url: URL, body: JsonObject): Future[Option[AuthRequest]] =
    AuthDependencies.from(c.env).fold(Future.successful(Option.empty[AuthRequest])) { base =>
      val client = SessionCookie.client(c.request)
      SessionService.resolve(base.sessions).run(SessionService.Attempt(SessionCookie.read(c.request), client)).map { resolution =>
        Some(AuthRequest(
          c.request,
          url,
          body,
          client,
          resolution,
          base,
          new WebAuthDependencies(c.env, c.executionCtx, url.hostname, base)
        ))
      }
    }

  /**
    * 例外の内容を応答とログに出さず、503にします
    *
    * @param work 要求の処理
    * @return Promise(成功 -> 処理の応答 | 失敗 -> 503の応答)
    */
  private def guarded(work: => Future[Response]): js.Promise[Response] = Future.unit.flatMap(_ => work).recover { case NonFatal(_) =>
    js.Dynamic.global.console.error("""{"event":"auth_request_failed"}""")
    rejected(AuthRejection.Unavailable)
  }.toJSPromise
}
