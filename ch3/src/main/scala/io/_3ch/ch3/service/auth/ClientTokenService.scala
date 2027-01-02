package io._3ch.ch3.service.auth

import io._3ch.ch3.common.model.auth.ClientTokenState
import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.ch3.model.auth.*
import io._3ch.ch3.model.entity.{AccountLog, ClientToken, ClientTokenLog, LogResult, Session, SessionType}
import io._3ch.ch3.model.posting.KeyIp

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 専ブラトークンの発行、引換、失効サービス
  *
  * トークンは一度だけ専ブラのセッションに引き換えられ、以後の投稿はCookieで認証する
  */
object ClientTokenService {

  /**
    * 依存関係
    *
    * readCredentialとcountFailuresを除き、最初の引数がStringの関数には内部アカウントIDを渡す
    *
    * @param sessions セッションの依存関係
    * @param issueCredential 専ブラトークンの資格情報の発行
    * @param readCredential 専ブラトークンの平文の検証
    * @param insertToken トークンの保存（ハッシュ、上限を渡し、一緒に失効したセッションのIDを受け取る）
    * @param bindToken トークンの使用済みへの変更とセッションの保存（使えなければNone、使えれば失効したセッションのID）
    * @param findToken 照合用のハッシュによるトークンの取得
    * @param listTokens トークンの一覧の取得
    * @param revokeToken トークンと紐づくセッションの失効（トークンID、現在時刻）
    * @param countFailures 接続元の引換の失敗数の取得（IPキー、この時刻より後）
    * @param addTokenLog トークンの利用の記録の追加
    * @param addAccountLog アカウント操作の記録の追加
    */
  final case class Dependencies(
      sessions: SessionService.Dependencies,
      issueCredential: String => Future[Credential],
      readCredential: String => Future[Option[Credential]],
      insertToken: (String, ClientToken, String, Int) => Future[Vector[String]],
      bindToken: (String, Session, String, Int, Int) => Future[Option[Vector[String]]],
      findToken: (String, String) => Future[Option[ClientToken]],
      listTokens: String => Future[Vector[ClientToken]],
      revokeToken: (String, String, Long) => Future[Boolean],
      countFailures: (String, Long) => Future[Int],
      addTokenLog: ClientTokenLog => Future[Unit],
      addAccountLog: AccountLog => Future[Unit]
  )

  /**
    * トークンの利用範囲
    *
    * 投稿だけに使える
    */
  private val PostScope = "post"

  /**
    * 発行したトークン
    *
    * @param token トークン
    * @param credential 利用者に一度だけ見せる資格情報
    */
  final case class Issued(token: ClientToken, credential: Credential)

  /**
    * トークンを使う要求
    *
    * @param token 利用者が送ったトークンの平文（メール欄の !# は除く）
    * @param client 要求元
    */
  final case class Attempt(token: String, client: AuthClient)

  /**
    * トークンの発行の入力
    *
    * @param context 発行を求めたセッション
    * @param client 要求元
    */
  final case class IssueInput(context: AuthContext, client: AuthClient)

  /**
    * トークンの失効の入力
    *
    * @param accountId 内部アカウントID
    * @param tokenId トークンID
    * @param client 要求元
    */
  final case class RevokeInput(accountId: String, tokenId: String, client: AuthClient)

  /**
    * 照合できたトークン
    *
    * @param token トークン
    * @param profile アカウント
    */
  private final case class Found(token: ClientToken, profile: AccountProfile)

  /**
    * 認証済みのアカウントに専ブラトークンを発行します
    *
    * 上限を超えた分は発行の古い順に、紐づくセッションと一緒に失効させる
    *
    * @param deps 依存関係
    * @return 入力から、発行したトークンか発行できない理由へのKleisli射
    */
  def issue(deps: Dependencies): Kleisli[Future, IssueInput, Either[ClientTokenRejection, Issued]] = Kleisli { input =>
    val account = input.context.profile.account
    val now = deps.sessions.nowMillis()
    if (!input.context.isAuthenticated || !input.context.profile.isActive)
      Future.successful(Left(ClientTokenRejection.AccountUnavailable))
    else deps.listTokens(account.id).flatMap { tokens =>
      if (SessionPolicy.tokenIssueExceeded(tokens.map(_.createdAt), now)) Future.successful(Left(ClientTokenRejection.RateLimited))
      else {
        val token = ClientToken(deps.sessions.newId(), account.id, None, PostScope, now, SessionPolicy.tokenExpiry(now), None, None)
        for {
          credential <- deps.issueCredential(account.id)
          revoked <- deps.insertToken(account.id, token, credential.hash, account.clientTokenLimit)
          _ <- recordAccount(deps, account.id, AccountEvent.ClientTokenIssued, token.id)
          _ <- Future.traverse(revoked) { id =>
            SessionService.record(deps.sessions, account.id, id, SessionEvent.LimitExceeded, None, input.client)
          }
        } yield Right(Issued(token, credential))
      }
    }
  }

  /**
    * トークンを引き換えられるかを、使用済みにせずに確かめます
    *
    * 引き換えられない場合は失敗を記録する（試行制限による拒否は記録しない）
    *
    * @param deps 依存関係
    * @return 要求から、アカウントか引き換えられない理由へのKleisli射
    */
  def check(deps: Dependencies): Kleisli[Future, Attempt, Either[ClientTokenRejection, AccountProfile]] =
    Kleisli(find(deps, _).map(_.map(_.profile)))

  /**
    * トークンを使用済みにし、専ブラのセッションを発行します
    *
    * 投稿確認画面と一緒にCookieを渡すために使う
    * 同じトークンが同時に届いても、発行するセッションは1つだけ
    * 成否を client_token_logs に記録する（試行制限による拒否は記録しない）
    *
    * @param deps 依存関係
    * @return 要求から、発行したセッションか引き換えられない理由へのKleisli射
    */
  def redeem(deps: Dependencies): Kleisli[Future, Attempt, Either[ClientTokenRejection, SessionService.Issued]] = Kleisli { attempt =>
    find(deps, attempt).flatMap {
      case Left(reason)                 => Future.successful(Left(reason))
      case Right(Found(token, profile)) =>
        val account = profile.account
        val session = SessionService.create(deps.sessions, account.id, SessionType.Client, attempt.client, Some(token.id))
        for {
          credential <- deps.sessions.issueCredential(account.id)
          bound <- deps.bindToken(account.id, session, credential.hash, account.sessionLimit, account.clientTokenPerUaLimit)
          result <- bound match {
            case None =>
              recordUse(deps, attempt.client, Some(account.id), Some(token), None, Some(ClientTokenRejection.AlreadyUsed))
                .map(_ => Left(ClientTokenRejection.AlreadyUsed))
            case Some(revoked) => for {
                _ <- recordUse(deps, attempt.client, Some(account.id), Some(token), Some(session), None)
                _ <- SessionService.recordIssued(deps.sessions, session, AuthMethod.ClientToken, attempt.client, revoked)
              } yield Right(SessionService.Issued(AuthContext(profile, session), credential))
          }
        } yield result
    }
  }

  /**
    * 専ブラのセッションが、このトークンの引換で発行されたものかを調べます
    *
    * 引換済みのトークンがメール欄に残っている投稿を、Cookieのセッションで受け付けるために使う
    *
    * @param deps 依存関係
    * @param context 検証済みのセッション
    * @return トークンの平文から、そのセッションを発行したトークンかの判定へのKleisli射
    */
  def isPaired(deps: Dependencies, context: AuthContext): Kleisli[Future, String, Boolean] = Kleisli { value =>
    deps.readCredential(value).flatMap {
      case Some(credential) if credential.accountId == context.accountId =>
        deps.findToken(credential.accountId, credential.hash)
          .map(token => context.session.clientTokensId.nonEmpty && token.map(_.id) == context.session.clientTokensId)
      case _ => Future.successful(false)
    }
  }

  /**
    * トークンと状態を発行の新しい順に取得します
    *
    * 失効済みと期限切れのトークンも、保存されている間は含める
    *
    * @param deps 依存関係
    * @return 内部アカウントIDからトークンと状態へのKleisli射
    */
  def list(deps: Dependencies): Kleisli[Future, String, Vector[(ClientToken, ClientTokenState)]] = Kleisli { accountId =>
    val now = deps.sessions.nowMillis()
    deps.listTokens(accountId).map(_.map(token => token -> SessionPolicy.resolveTokenState(token, now)))
  }

  /**
    * トークンと、紐づくセッションを失効させます
    *
    * 未使用のトークンにも使える
    * 失効済みか、該当するトークンが無ければfalse
    *
    * @param deps 依存関係
    * @return 入力から失効の成否へのKleisli射
    */
  def revoke(deps: Dependencies): Kleisli[Future, RevokeInput, Boolean] = Kleisli { input =>
    val account = input.accountId
    for {
      sessions <- deps.sessions.listSessions(account)
      revoked <- deps.revokeToken(account, input.tokenId, deps.sessions.nowMillis())
      _ <- if (revoked) recordAccount(deps, account, AccountEvent.ClientTokenRevoked, input.tokenId) else Future.unit
      _ <- Future.traverse(sessions.filter(session => revoked && !session.isDisabled && session.clientTokensId.contains(input.tokenId))) {
        session => SessionService.record(deps.sessions, account, session.id, SessionEvent.Revoked, None, input.client)
      }
    } yield revoked
  }

  private def find(deps: Dependencies, attempt: Attempt): Future[Either[ClientTokenRejection, Found]] = {
    def reject(
        reason: ClientTokenRejection,
        accountId: Option[String],
        token: Option[ClientToken]
    ): Future[Either[ClientTokenRejection, Found]] =
      recordUse(deps, attempt.client, accountId, token, None, Some(reason)).map(_ => Left(reason))
    val now = deps.sessions.nowMillis()
    // トークンを調べる前に数えて、存在しないトークンの試行も制限する
    deps.countFailures(KeyIp.of(attempt.client.ip), now - AuthRatePolicy.Window).flatMap { failures =>
      if (AuthRatePolicy.ClientTokenFailure.exceeded(failures)) Future.successful(Left(ClientTokenRejection.RateLimited))
      else if (attempt.client.userAgent.trim.isEmpty) reject(ClientTokenRejection.UserAgentMissing, None, None)
      else deps.readCredential(attempt.token).flatMap {
        case None             => reject(ClientTokenRejection.Malformed, None, None)
        case Some(credential) =>
          val account = credential.accountId
          (deps.findToken(account, credential.hash), SessionService.findProfile(deps.sessions).run(account)).tupled.flatMap {
            case (Some(token), Some(profile)) =>
              ClientTokenRejection.check(token, now)
                .orElse(Option.when(!profile.isActive || profile.state.isUnauthenticated)(ClientTokenRejection.AccountUnavailable))
                .fold(Future.successful(Right(Found(token, profile)): Either[ClientTokenRejection, Found]))(
                  reject(_, Some(account), Some(token))
                )
            case (token, _) => reject(ClientTokenRejection.NotFound, Some(account), token)
          }
      }
    }
  }

  /**
    * トークンの利用の成否を記録します
    *
    * reason が無ければ成功
    *
    * @param deps 依存関係
    * @param client 要求元
    * @param accountId 内部アカウントID
    * @param token 使ったトークン
    * @param session 発行したセッション
    * @param reason 引き換えられない理由
    */
  private def recordUse(
      deps: Dependencies,
      client: AuthClient,
      accountId: Option[String],
      token: Option[ClientToken],
      session: Option[Session],
      reason: Option[ClientTokenRejection]
  ): Future[Unit] = deps.addTokenLog(ClientTokenLog(
    deps.sessions.newId(),
    accountId,
    token.map(_.id),
    session.map(_.id),
    if (reason.isEmpty) LogResult.Success else LogResult.Failure,
    reason.map(_.code),
    Some(client.ip),
    Some(client.userAgent),
    deps.sessions.nowMillis()
  ))

  private def recordAccount(deps: Dependencies, accountId: String, event: AccountEvent, tokenId: String): Future[Unit] =
    deps.addAccountLog(AccountLog(
      deps.sessions.newId(),
      Some(accountId),
      event.code,
      None,
      None,
      Some(s"""{"client_token_id":"$tokenId"}"""),
      deps.sessions.nowMillis()
    ))
}
