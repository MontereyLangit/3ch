package io._3ch.bbs.service.auth

import cats.data.Kleisli
import io._3ch.bbs.model.auth.*
import io._3ch.bbs.model.entity.{AccountLog, SessionType}
import io._3ch.bbs.model.posting.KeyIp

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 投稿（bbs.cgi）で使う認証サービス
  *
  * 使い方は docs/auth-backend.md を参照
  */
object PostingAuthenticationService {

  /**
    * 依存関係
    *
    * @param sessions セッションの依存関係
    * @param tokens 専ブラトークンの依存関係
    * @param createAccount 未認証のアカウントの作成（内部アカウントID、端末ID、現在時刻）
    * @param countIssued 接続元のセッションの発行数の取得（IPキー、認証手段、この時刻より後）
    */
  final case class Dependencies(
      sessions: SessionService.Dependencies,
      tokens: ClientTokenService.Dependencies,
      createAccount: (String, Option[String], Long) => Future[Unit],
      countIssued: (String, AuthMethod, Long) => Future[Int]
  )

  /**
    * 投稿の認証の入力
    *
    * @param cookie WrtAgreementKey Cookieの値
    * @param token メール欄の !# に続くトークンの平文
    * @param client 要求元
    */
  final case class Attempt(cookie: Option[String], token: Option[String], client: AuthClient)

  /**
    * 投稿の認証の結果
    */
  enum Outcome {

    /**
      * 有効なセッションもトークンも無い
      *
      * 認証不要の板の専ブラなら、投稿確認の後に [[issueAnonymous]] でセッションを発行する
      *
      * @param reason Cookieがあったのに使えなかった理由
      */
    case Anonymous(reason: Option[SessionRejection])

    /**
      * 有効なセッションがある
      *
      * 認証が必要な板では、さらに context.isAuthenticated を確かめること
      *
      * @param context セッションとアカウント
      */
    case Active(context: AuthContext)

    /**
      * アカウントが停止中か削除済みなので、投稿を拒否する
      *
      * @param context セッションとアカウント
      */
    case Restricted(context: AuthContext)

    /**
      * トークンは未使用で有効
      *
      * 投稿確認画面を出し、確認の後に [[ClientTokenService.redeem]] で引き換える
      *
      * @param profile トークンを発行したアカウント
      */
    case ConfirmToken(profile: AccountProfile)

    /**
      * トークンが使えないので、投稿を拒否する
      *
      * Cookieや未認証での投稿に切り替えないこと
      *
      * @param reason 使えない理由
      */
    case TokenRejected(reason: ClientTokenRejection)
  }

  /**
    * Cookieとトークンから、投稿者の認証状態を求めます
    *
    * トークンがあれば、それを優先する
    * 引換済みのトークンは、その引換で発行したセッションのCookieと一緒に届いたときだけ受け付ける
    * 使えないトークンは記録するが、それ以外は何も保存しない
    *
    * @param deps 依存関係
    * @return 入力から認証の結果へのKleisli射
    */
  def authenticate(deps: Dependencies): Kleisli[Future, Attempt, Outcome] = Kleisli { attempt =>
    SessionService.resolve(deps.sessions).run(SessionService.Attempt(attempt.cookie, attempt.client)).flatMap { resolution =>
      val session = resolution match {
        case SessionService.Resolution.Anonymous(reason)   => Outcome.Anonymous(reason)
        case SessionService.Resolution.Restricted(context) => Outcome.Restricted(context)
        case SessionService.Resolution.Active(context)     => Outcome.Active(context)
      }
      attempt.token.fold(Future.successful(session)) { token =>
        val paired = session match {
          case Outcome.Active(context)     => ClientTokenService.isPaired(deps.tokens, context).run(token)
          case Outcome.Restricted(context) => ClientTokenService.isPaired(deps.tokens, context).run(token)
          case _                           => Future.successful(false)
        }
        paired.flatMap { same =>
          if (same) Future.successful(session)
          else ClientTokenService.check(deps.tokens).run(ClientTokenService.Attempt(token, attempt.client))
            .map(_.fold(Outcome.TokenRejected(_), Outcome.ConfirmToken(_)))
        }
      }
    }
  }

  /**
    * 未認証のアカウントを作り、専ブラのセッションを発行します
    *
    * 認証不要の板への初回の書き込みで、利用者が投稿確認画面で確認した後に使う
    * 板が認証不要かどうかと、専ブラかどうかは呼び出し側で確かめること
    * 接続元ごとの発行数を制限する
    *
    * @param deps 依存関係
    * @return 要求元から、発行したセッションか発行できない理由へのKleisli射
    */
  def issueAnonymous(deps: Dependencies): Kleisli[Future, AuthClient, Either[AuthRejection, SessionService.Issued]] = Kleisli { client =>
    val now = deps.sessions.nowMillis()
    if (client.userAgent.trim.isEmpty) Future.successful(Left(AuthRejection.UserAgentMissing))
    else deps.countIssued(KeyIp.of(client.ip), AuthMethod.Anonymous, now - AuthRatePolicy.Window).flatMap { issued =>
      if (AuthRatePolicy.AnonymousIssue.exceeded(issued)) Future.successful(Left(AuthRejection.RateLimited))
      else {
        val id = deps.sessions.newId()
        for {
          _ <- deps.createAccount(id, None, now)
          _ <- deps.tokens.addAccountLog(AccountLog(deps.sessions.newId(), Some(id), AccountEvent.Created.code, None, Some(0), None, now))
          found <- SessionService.findProfile(deps.sessions).run(id)
          profile <- found.fold(Future.failed(new IllegalStateException("created account is missing")))(Future.successful)
          issued <- SessionService.issue(deps.sessions).run(
            SessionService.IssueInput(profile, SessionType.Client, AuthMethod.Anonymous, client, None)
          )
        } yield Right(issued)
      }
    }
  }
}
