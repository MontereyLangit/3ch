package io._3ch.ch3.service.posting

import io._3ch.ch3.model.auth.{AuthClient, AuthContext}
import io._3ch.ch3.model.entity.SessionType
import io._3ch.ch3.model.posting.moderation.PostingAccess
import io._3ch.ch3.model.posting.{PhoebeLevel, PostingContext, PostingError, PostingUser}
import io._3ch.ch3.service.auth.{ClientTokenService, PostingAuthenticationService}
import io._3ch.ch3.service.posting.ports.{Admission, PostingUserSource}
import io._3ch.ch3.common.model.BbsSettings

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * PHOEBEによる投稿者の認証サービス
  *
  * 投稿先と通信種別を解決した後で問い合わせる
  */
object PostingUserService {

  /**
    * 依存関係
    *
    * @param posting 投稿の認証の依存関係
    * @param clientTokens 専ブラトークンの依存関係
    * @param listBans 接続元IPとアカウントにかかる焼規制の解除時刻（Unixミリ秒）の取得
    * @param issueCookie 資格情報と期限（Unixミリ秒）からSet-Cookieの値を返す関数
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      posting: PostingAuthenticationService.Dependencies,
      clientTokens: ClientTokenService.Dependencies,
      listBans: (String, AuthContext) => Future[Vector[Long]],
      issueCookie: (String, Long) => Option[String],
      nowMillis: () => Long
  )

  /**
    * 投稿の接続元
    *
    * @param client 要求元
    * @param cookie セッションのCookieの値
    * @param canIssueCookie セッションのCookieの発行可否フラグ
    * @param origin Originヘッダーの値
    * @param ownOrigin 要求先のオリジン
    */
  final case class Connection(
      client: AuthClient,
      cookie: Option[String],
      canIssueCookie: Boolean,
      origin: Option[String],
      ownOrigin: String
  )

  /**
    * 認証経路で投稿者を判定する PostingUserSource を返します
    *
    * Webと専ブラのセッションは相互に流用しない
    * 専ブラにはセッションを発行して確認画面を出し、そのCookieを付けた再送を確認済みとして扱う
    *
    * @param dependencies 依存関係（認証を使えない環境ではNone）
    * @param connection 投稿の接続元
    * @return PostingUserSource
    */
  def source(dependencies: Option[Dependencies], connection: Connection): PostingUserSource = new PostingUserSource {
    import PostingAuthenticationService.Outcome

    def admit(ctx: PostingContext, board: BbsSettings, token: Option[String]): Future[Admission] = {
      import connection.{client, cookie, origin}
      val form = ctx.form
      val required = PhoebeLevel.required(board, ctx.settings)
      val denied = Admission.Denied(PostingError.Authentication, ctx)
      def active(auth: AuthContext): Admission = {
        val resolved = ctx.copy(auth = Some(auth))
        if (
          !auth.profile.isActive || (auth.sessionType == SessionType.Client) != form.isMonazilla ||
          (!auth.isAuthenticated && (!form.isMonazilla || required >= 3))
        )
          Admission.Denied(PostingError.Authentication, resolved)
        else if (auth.lv < required) Admission.Denied(PostingError.MinimumLevel(required), resolved)
        else {
          val username = auth.profile.account.username.filter(_ => auth.isAuthenticated)
          val visible = resolved.copy(form = form.copy(showId = form.showId && username.nonEmpty))
          Admission.Allowed(visible, Some(PostingUser(auth.accountId, username.getOrElse(""))))
        }
      }

      def confirm(deps: Dependencies): Future[Admission] = {
        val issued = token match {
          case Some(value) => ClientTokenService.redeem(deps.clientTokens).run(ClientTokenService.Attempt(value, client)).map(_.toOption)
          case None        => PostingAuthenticationService.issueAnonymous(deps.posting).run(client).map(_.toOption)
        }
        issued.map(_.flatMap { session =>
          deps.issueCookie(session.credential.value, session.context.session.expiresAt)
        }.fold[Admission](denied)(Admission.Confirm(_)))
      }

      if (
        !connection.canIssueCookie || origin.exists(_ != connection.ownOrigin) ||
        (!form.isMonazilla && (token.nonEmpty || origin.isEmpty))
      ) Future.successful(denied)
      else dependencies.fold(Future.successful[Admission](denied)) { deps =>
        PostingAuthenticationService.authenticate(deps.posting)
          .run(PostingAuthenticationService.Attempt(cookie, token, client)).flatMap {
            case Outcome.Active(auth)     => Future.successful(active(auth))
            case Outcome.Restricted(auth) => Future.successful(Admission.Denied(PostingError.Authentication, ctx.copy(auth = Some(auth))))
            case Outcome.ConfirmToken(profile) if form.isMonazilla && profile.isActive && profile.account.lv >= required => confirm(deps)
            case Outcome.Anonymous(None) if cookie.isEmpty && form.isMonazilla && required == 0                          => confirm(deps)
            case _ => Future.successful(denied)
          }.flatMap {
            case accepted @ Admission.Allowed(resolved, _) => resolved.auth.fold(Future.successful[Admission](denied)) { auth =>
                deps.listBans(client.ip, auth).map { expiries =>
                  PostingAccess.check(false, Some(auth.status), expiries, deps.nowMillis()) match {
                    case Some(_) => Admission.Denied(PostingError.Burned, resolved)
                    case None    => accepted
                  }
                }.recover { case NonFatal(_) => Admission.Denied(PostingError.Authentication, resolved) }
              }
            case other => Future.successful(other)
          }.recover { case NonFatal(_) => denied }
      }
    }
  }
}
