package io._3ch.bbs.handler

import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, URL}
import io._3ch.bbs.handler.auth.{ConfirmationCookie, SessionCookie}
import io._3ch.bbs.model.auth.AuthContext
import io._3ch.bbs.model.posting.moderation.PostingAccess
import io._3ch.bbs.repository.impl.PostingBanRepository
import io._3ch.bbs.model.entity.SessionType
import io._3ch.bbs.model.posting.{PhoebeLevel, PostingContext, PostingError, PostingUser}
import io._3ch.bbs.service.auth.{ClientTokenService, PostingAuthenticationService, SessionService}
import io._3ch.bbs.service.posting.ports.{Admission, PostingUserSource}
import io._3ch.common.model.BbsSettings
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * PHOEBEによる投稿者の認証
  *
  * 投稿先と通信種別を解決した後で問い合わせる
  */
object PostingUserResolver {

  /**
    * 認証経路で投稿者を判定する PostingUserSource を生成します
    *
    * Webと専ブラのセッションは相互に流用しない
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @return PostingUserSource
    */
  def live(request: Request, env: WorkerEnv): PostingUserSource = new PostingUserSource {
    import PostingAuthenticationService.Outcome

    def admit(ctx: PostingContext, board: BbsSettings, token: Option[String]): Future[Admission] = {
      val form = ctx.form
      val client = SessionCookie.client(request)
      val cookie = SessionCookie.read(request)
      val required = PhoebeLevel.required(board, ctx.settings)
      val denied = Admission.Denied(PostingError.Authentication, ctx)
      def active(auth: AuthContext, issued: Option[String]): Admission = {
        val resolved = ctx.copy(auth = Some(auth), sessionCookie = issued)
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

      def confirm(deps: AuthDependencies): Future[Admission] = {
        val now = deps.sessions.nowMillis()
        val proof = ConfirmationCookie.read(request)
        val stamp = proof.flatMap(_.takeWhile(_ != '.').toLongOption)
          .filter(t => t <= now && t > now - ConfirmationCookie.LifetimeMillis)
        val at = stamp.getOrElse(now)
        val target = if (ctx.creating) "" else form.key
        val fields = List(
          at.toString,
          client.ip,
          client.userAgent,
          token.getOrElse(""),
          form.bbs,
          target,
          form.subject,
          form.name,
          form.mail,
          form.message,
          form.showId.toString,
          form.noNusi.toString
        )
        val input = fields.map(s => s"${s.length}:$s").mkString
        deps.crypto.mac("posting-confirm", input).flatMap { mac =>
          val expected = s"$at.$mac"
          if (stamp.isEmpty || !proof.contains(expected))
            Future.successful(ConfirmationCookie.issue(request.url, expected).fold[Admission](denied)(Admission.Confirm(_)))
          else {
            val exchange = token match {
              case Some(value) => ClientTokenService.redeem(deps.clientTokens)
                  .run(ClientTokenService.Attempt(value, client)).map(_.toOption)
              case None => PostingAuthenticationService.issueAnonymous(deps.posting).run(client).map(_.toOption)
            }
            exchange.map(_.fold[Admission](denied) { issued =>
              active(issued.context, SessionCookie.issue(request.url, issued.credential.value, issued.context.session.expiresAt, now))
            })
          }
        }
      }

      val origin = Option(request.headers.get("Origin"))
      if (
        SessionCookie.clear(request.url).isEmpty || origin.exists(_ != new URL(request.url).origin) ||
        (!form.isMonazilla && (token.nonEmpty || origin.isEmpty))
      ) Future.successful(denied)
      else AuthDependencies.from(env).fold(Future.successful[Admission](denied)) { deps =>
        PostingAuthenticationService.authenticate(deps.posting)
          .run(PostingAuthenticationService.Attempt(cookie, token, client)).flatMap {
            case Outcome.Active(auth)     => Future.successful(active(auth, None))
            case Outcome.Restricted(auth) => Future.successful(Admission.Denied(PostingError.Authentication, ctx.copy(auth = Some(auth))))
            case Outcome.ConfirmToken(profile) if form.isMonazilla && profile.isActive && profile.account.lv >= required => confirm(deps)
            case Outcome.Anonymous(None) if cookie.isEmpty && form.isMonazilla && required == 0                          => confirm(deps)
            case _ => Future.successful(denied)
          }.flatMap {
            case accepted @ Admission.Allowed(resolved, _) => resolved.auth.fold(Future.successful[Admission](denied)) { auth =>
                PostingBanRepository.expiries(env, deps.crypto, client.ip, auth).map { expiries =>
                  PostingAccess.check(false, Some(auth.status), expiries, deps.sessions.nowMillis()) match {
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
