package io._3ch.ch3.service.auth

import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.ch3.model.auth.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * Turnstileと端末情報による、登録の要らない認証（Client-ID認証）サービス
  */
object ClientIdService {
  import SignInService.*

  /**
    * 依存関係
    *
    * @param signIn 認証に共通する依存関係
    * @param authenticateClient アカウントへのUser-Agentの記録（内部アカウントID、User-Agent、現在時刻を渡し、正式登録済みか利用できないアカウントならfalse）
    */
  final case class Dependencies(signIn: SignInService.Dependencies, authenticateClient: (String, String, Long) => Future[Boolean])

  /**
    * 認証の入力
    *
    * @param turnstileToken Turnstileのトークン
    * @param device 端末情報
    * @param client 要求元
    * @param current 今のセッション
    */
  final case class Input(turnstileToken: String, device: Option[DeviceObservation], client: AuthClient, current: Option[AuthContext])

  /**
    * Client-ID認証を行い、Webのセッションを発行します
    *
    * 未登録のアカウントのセッションがあれば、そのアカウントを引き継ぐ
    * 正式登録済みのアカウントでは、Client-IDに戻さず拒否する
    *
    * @param deps 依存関係
    * @return 入力から、発行したセッションか拒否の理由へのKleisli射
    */
  def authenticate(deps: Dependencies): Kleisli[Future, Input, Either[AuthRejection, SessionService.Issued]] = Kleisli { input =>
    val signIn = deps.signIn
    val method = AuthMethod.ClientId
    (for {
      _ <- admit(signIn, input.client, Some(AuthRatePolicy.ClientIdIssue))
      _ <- require(!input.current.exists(_.isRegistered), AuthRejection.AlreadyRegistered)
      device <- checkDevice(signIn, input.device, input.client, method)
      _ <- verifyTurnstile(signIn, input.turnstileToken, input.client, method)
      accountId <- run(takeOver(signIn, input.current))
      _ <- run(bindDevice(signIn, accountId, device, input.device.exists(_.isPersonal)))
      verified <- run(deps.authenticateClient(accountId, input.client.userAgent, signIn.sessions.nowMillis()))
      _ <- require(verified, AuthRejection.AlreadyRegistered)
      _ <- run(logAccount(signIn, accountId, AccountEvent.ClientIdVerified, Map.empty))
      issued <- complete(signIn, accountId, method, input.client, input.current)
    } yield issued).value
  }
}
