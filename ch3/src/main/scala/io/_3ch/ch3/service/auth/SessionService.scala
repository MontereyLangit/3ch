package io._3ch.ch3.service.auth

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.ch3.model.auth.*
import io._3ch.ch3.model.entity.{Account, AccountAuthState, AccountRole, Session, SessionLog, SessionType}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * セッションの検証、発行、延長、失効サービス
  */
object SessionService {

  /**
    * 依存関係
    *
    * readCredentialを除き、最初の引数がStringの関数には内部アカウントIDを渡す
    *
    * @param issueCredential セッションの資格情報の発行
    * @param readCredential Cookieの値の検証
    * @param findAccount アカウントの取得
    * @param findAuthState アカウントが持つ認証手段の取得
    * @param listRoles アカウントの権限の取得
    * @param findSession 照合用のハッシュによるセッションの取得
    * @param insertSession セッションの保存（ハッシュ、全体の上限、同じUser-Agentの上限、置き換え元のセッションのIDを渡し、失効したセッションのIDを受け取る）
    * @param renewSession セッションの期限の延長（セッションID、現在時刻、新しい期限）
    * @param revokeSession セッションの失効（セッションID、現在時刻）
    * @param revokeSessions 全セッションと全専ブラトークンの失効（現在時刻、残すセッションのID）
    * @param listSessions セッションの一覧の取得
    * @param addSessionLog セッションの記録の追加
    * @param newId IDの生成
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      issueCredential: String => Future[Credential],
      readCredential: String => Future[Option[Credential]],
      findAccount: String => Future[Option[Account]],
      findAuthState: String => Future[Option[AccountAuthState]],
      listRoles: String => Future[Vector[AccountRole]],
      findSession: (String, String) => Future[Option[Session]],
      insertSession: (String, Session, String, Int, Int, Option[String]) => Future[Vector[String]],
      renewSession: (String, String, Long, Long) => Future[Boolean],
      revokeSession: (String, String, Long) => Future[Boolean],
      revokeSessions: (String, Long, Option[String]) => Future[Vector[String]],
      listSessions: String => Future[Vector[Session]],
      addSessionLog: SessionLog => Future[Unit],
      newId: () => String,
      nowMillis: () => Long
  )

  /**
    * セッションの検証の入力
    *
    * @param cookie WrtAgreementKey Cookieの値
    * @param client 要求元
    */
  final case class Attempt(cookie: Option[String], client: AuthClient)

  /**
    * セッションの検証の結果
    */
  enum Resolution {

    /**
      * 有効なセッションが無い
      *
      * @param reason Cookieがあったのに使えなかった理由
      */
    case Anonymous(reason: Option[SessionRejection])

    /**
      * セッションは有効だが、アカウントが停止中か削除済み
      *
      * @param context セッションとアカウント
      */
    case Restricted(context: AuthContext)

    /**
      * 有効なセッション
      *
      * アカウントが未認証の場合もある
      *
      * @param context セッションとアカウント
      */
    case Active(context: AuthContext)
  }

  /**
    * セッションの発行の入力
    *
    * @param profile アカウント
    * @param kind 種類
    * @param method 使った認証手段
    * @param client 要求元
    * @param replaced 発行と同時に失効させる、同じアカウントのセッションのID
    */
  final case class IssueInput(
      profile: AccountProfile,
      kind: SessionType,
      method: AuthMethod,
      client: AuthClient,
      replaced: Option[String]
  )

  /**
    * 発行したセッション
    *
    * @param context セッションとアカウント
    * @param credential Cookieに入れる資格情報
    */
  final case class Issued(context: AuthContext, credential: Credential)

  /**
    * アカウントと、認証・認可の判断に使う情報を取得します
    *
    * @param deps 依存関係
    * @return 内部アカウントIDからアカウントへのKleisli射
    */
  def findProfile(deps: Dependencies): Kleisli[Future, String, Option[AccountProfile]] = Kleisli { accountId =>
    (deps.findAccount(accountId), deps.findAuthState(accountId), deps.listRoles(accountId)).mapN { (account, state, roles) =>
      account.zip(state).map(AccountProfile(_, _, roles))
    }
  }

  /**
    * Cookieの値からセッションとアカウントを確かめます
    *
    * 保存と記録はしない
    * ストレージの読み取りに失敗したらFutureの失敗になるので、未認証として扱わないこと
    *
    * @param deps 依存関係
    * @return 入力から検証の結果へのKleisli射
    */
  def resolve(deps: Dependencies): Kleisli[Future, Attempt, Resolution] = Kleisli { attempt =>
    def reject(reason: SessionRejection): Resolution = Resolution.Anonymous(Some(reason))
    attempt.cookie.fold(Future.successful(Resolution.Anonymous(None): Resolution)) { value =>
      deps.readCredential(value).flatMap {
        case None             => Future.successful(reject(SessionRejection.Malformed))
        case Some(credential) =>
          (deps.findSession(credential.accountId, credential.hash), findProfile(deps).run(credential.accountId)).mapN {
            case (Some(session), Some(profile)) =>
              SessionPolicy.check(session, profile.account.clientId, attempt.client.userAgent, deps.nowMillis())
                .fold {
                  val context = AuthContext(profile, session)
                  if (profile.isActive) Resolution.Active(context) else Resolution.Restricted(context)
                }(reject)
            case _ => reject(SessionRejection.NotFound)
          }
      }
    }
  }

  /**
    * セッションを発行し、記録します
    *
    * 同時セッション数はアカウントの設定で制限し、超えた分は発行の古い順に失効させる
    * 専ブラトークンの引換には使わない（[[ClientTokenService.redeem]]）
    *
    * @param deps 依存関係
    * @return 入力から発行したセッションへのKleisli射
    */
  def issue(deps: Dependencies): Kleisli[Future, IssueInput, Issued] = Kleisli { input =>
    val account = input.profile.account
    val session = create(deps, account.id, input.kind, input.client, None)
    for {
      credential <- deps.issueCredential(account.id)
      revoked <-
        deps.insertSession(account.id, session, credential.hash, account.sessionLimit, account.clientTokenPerUaLimit, input.replaced)
      _ <- recordIssued(deps, session, input.method, input.client, revoked)
      _ <- input.replaced.fold(Future.unit)(record(deps, account.id, _, SessionEvent.Revoked, None, input.client))
    } yield Issued(AuthContext(input.profile, session), credential)
  }

  /**
    * 利用が続いているセッションの期限を延ばします
    *
    * 延ばしたら、返した期限で同じ値のCookieを出し直すこと
    * 期限はUnixミリ秒
    * 延ばさなければNone
    *
    * @param deps 依存関係
    * @return 検証済みのセッションから新しい期限へのKleisli射
    */
  def renew(deps: Dependencies): Kleisli[Future, AuthContext, Option[Long]] = Kleisli { context =>
    val now = deps.nowMillis()
    SessionPolicy.renewal(context.session, now).fold(Future.successful(Option.empty[Long])) { expiry =>
      deps.renewSession(context.accountId, context.session.id, now, expiry).map(Option.when(_)(expiry))
    }
  }

  /**
    * セッションの失効の入力
    *
    * @param accountId 内部アカウントID
    * @param sessionId セッションID
    * @param client 要求元
    */
  final case class RevokeInput(accountId: String, sessionId: String, client: AuthClient)

  /**
    * 1つのセッションを、紐づく専ブラトークンと一緒に失効させます
    *
    * 他のアカウントのセッションは対象にならない
    * 失効済みか、該当するセッションが無ければfalse
    *
    * @param deps 依存関係
    * @return 入力から失効の成否へのKleisli射
    */
  def revoke(deps: Dependencies): Kleisli[Future, RevokeInput, Boolean] = Kleisli { input =>
    deps.revokeSession(input.accountId, input.sessionId, deps.nowMillis()).flatMap { revoked =>
      if (revoked) record(deps, input.accountId, input.sessionId, SessionEvent.Revoked, None, input.client).map(_ => true)
      else Future.successful(false)
    }
  }

  /**
    * 全セッションの失効の入力
    *
    * @param accountId 内部アカウントID
    * @param keep 残すセッションのID
    * @param client 要求元
    */
  final case class RevokeAllInput(accountId: String, keep: Option[String], client: AuthClient)

  /**
    * 全セッションと、未使用のものを含む全専ブラトークンを失効させます
    *
    * keepのセッションと、それに紐づく専ブラトークンは残す
    *
    * @param deps 依存関係
    * @return 入力から失効させたセッションの数へのKleisli射
    */
  def revokeAll(deps: Dependencies): Kleisli[Future, RevokeAllInput, Int] = Kleisli { input =>
    deps.revokeSessions(input.accountId, deps.nowMillis(), input.keep).flatMap { ids =>
      Future.traverse(ids)(record(deps, input.accountId, _, SessionEvent.Revoked, None, input.client)).map(_ => ids.length)
    }
  }

  /**
    * 有効なセッションを発行の新しい順に取得します
    *
    * @param deps 依存関係
    * @return 内部アカウントIDからセッションへのKleisli射
    */
  def list(deps: Dependencies): Kleisli[Future, String, Vector[Session]] = Kleisli { accountId =>
    deps.listSessions(accountId).map(_.filter(_.isActive(deps.nowMillis())))
  }

  /**
    * 保存前のセッションを作ります
    *
    * @param deps 依存関係
    * @param accountId 内部アカウントID
    * @param kind 種類
    * @param client 要求元
    * @param tokenId 紐づける専ブラトークンのID
    * @return セッション
    */
  private[auth] def create(
      deps: Dependencies,
      accountId: String,
      kind: SessionType,
      client: AuthClient,
      tokenId: Option[String]
  ): Session = {
    val now = deps.nowMillis()
    Session(
      id = deps.newId(),
      accountsId = accountId,
      clientTokensId = tokenId,
      `type` = kind,
      userAgent = Some(client.userAgent),
      isDisabled = false,
      lastPosted = None,
      createdAt = now,
      expiresAt = SessionPolicy.sessionExpiry(kind, now),
      revokedAt = None
    )
  }

  /**
    * セッションの発行と、上限を超えたセッションの失効を記録します
    *
    * @param deps 依存関係
    * @param session 発行したセッション
    * @param method 使った認証手段
    * @param client 要求元
    * @param revoked 失効したセッションのID
    */
  private[auth] def recordIssued(
      deps: Dependencies,
      session: Session,
      method: AuthMethod,
      client: AuthClient,
      revoked: Vector[String]
  ): Future[Unit] = for {
    _ <- record(deps, session.accountsId, session.id, SessionEvent.Issued, Some(method), client)
    _ <- Future.traverse(revoked)(record(deps, session.accountsId, _, SessionEvent.LimitExceeded, None, client))
  } yield ()

  /**
    * セッションの出来事を記録します
    *
    * @param deps 依存関係
    * @param accountId 内部アカウントID
    * @param sessionId セッションID
    * @param event 出来事
    * @param method 使った認証手段
    * @param client 要求元
    */
  private[auth] def record(
      deps: Dependencies,
      accountId: String,
      sessionId: String,
      event: SessionEvent,
      method: Option[AuthMethod],
      client: AuthClient
  ): Future[Unit] = deps.addSessionLog(SessionLog(
    deps.newId(),
    Some(accountId),
    Some(sessionId),
    event.code,
    method.map(_.code),
    Some(client.ip),
    Some(client.userAgent),
    deps.nowMillis()
  ))
}
