package io._3ch.ch3.service.auth

import cats.data.{EitherT, Kleisli}
import cats.instances.future.*
import io._3ch.ch3.model.auth.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 本人によるアカウントの設定サービス
  */
object AccountService {
  import SignInService.*

  /**
    * 依存関係
    *
    * @param signIn 認証に共通する依存関係
    * @param tokens 専ブラトークンの依存関係
    * @param isUsernameUsed ユーザー名が使われているかの確認（板名を含む）
    * @param chooseUsername ユーザー名の決定（内部アカウントID、ユーザー名、現在時刻を渡し、決定済みか使われていればfalse）
    */
  final case class Dependencies(
      signIn: SignInService.Dependencies,
      tokens: ClientTokenService.Dependencies,
      isUsernameUsed: String => Future[Boolean],
      chooseUsername: (String, String, Long) => Future[Boolean]
  )

  /**
    * ユーザー名の決定の入力
    *
    * @param context 今のセッション
    * @param username ユーザー名
    */
  final case class UsernameInput(context: AuthContext, username: String)

  /**
    * OAuthだけで登録したアカウントのユーザー名を決めます
    *
    * 決められるのは一度だけ
    *
    * @param deps 依存関係
    * @return 入力から、決めたユーザー名か拒否の理由へのKleisli射
    */
  def chooseUsername(deps: Dependencies): Kleisli[Future, UsernameInput, Either[AuthRejection, String]] = Kleisli { input =>
    val account = input.context.profile.account
    (for {
      _ <- require(input.context.isRegistered, AuthRejection.SignInRequired)
      _ <- require(account.username.isEmpty, AuthRejection.AlreadyRegistered)
      username <- required(Username.parse(input.username), AuthRejection.UsernameInvalid)
      used <- run(deps.isUsernameUsed(username.value))
      _ <- require(!used && !Username.isReserved(username), AuthRejection.UsernameTaken)
      chosen <- run(deps.chooseUsername(account.id, username.value, deps.signIn.sessions.nowMillis()))
      _ <- require(chosen, AuthRejection.UsernameTaken)
      _ <- run(logAccount(deps.signIn, account.id, AccountEvent.UsernameChosen, Map.empty))
    } yield username.value).value
  }

  /**
    * 専ブラトークンの発行の入力
    *
    * @param context 今のセッション
    * @param turnstileToken Turnstileのトークン
    * @param client 要求元
    */
  final case class ClientTokenInput(context: AuthContext, turnstileToken: String, client: AuthClient)

  /**
    * Turnstileを検証してから、専ブラトークンを発行します
    *
    * @param deps 依存関係
    * @return 入力から、発行したトークンか拒否の理由へのKleisli射
    */
  def issueClientToken(deps: Dependencies): Kleisli[Future, ClientTokenInput, Either[AuthRejection, ClientTokenService.Issued]] =
    Kleisli { input =>
      (for {
        _ <- admit(deps.signIn, input.client)
        _ <- require(input.context.isAuthenticated, AuthRejection.SignInRequired)
        _ <- verifyTurnstile(deps.signIn, input.turnstileToken, input.client, AuthMethod.ClientToken)
        issued <- run(ClientTokenService.issue(deps.tokens).run(ClientTokenService.IssueInput(input.context, input.client)))
        token <- EitherT.fromEither[Future](issued.left.map {
          case ClientTokenRejection.RateLimited => AuthRejection.RateLimited
          case _                                => AuthRejection.AccountUnavailable
        })
      } yield token).value
    }
}
