package io._3ch.bbs.handler

import io._3ch.bbs.service.auth.PostingAccountService
import io._3ch.bbs.service.posting.{PostingOutcome, PostingPorts, PostingRequest, PostingService}
import io._3ch.bbs.service.posting.ports.{Clock, PostRateLog, Random}
import io._3ch.bbs.domain.account.AuthenticationFailure
import io._3ch.bbs.domain.posting.PostingError
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.handler.auth.{AuthEnv, SessionCredentials}
import io._3ch.bbs.hash.WebHasher
import io._3ch.common.domain.account.AccountRejection
import io._3ch.bbs.rendering.MonazillaRenderer
import io._3ch.bbs.views.monazilla.{PostingErrorView, PostingSuccessView}
import japgolly.scalajs.react.vdom.html_<^.VdomElement
import io._3ch.bbs.repository.{
  AccountRepository, ArchiveIndexRepository, BoardRepository, CapRepository, ModerationRuleRepository, ThreadRepository,
  UserAgentTableRepository, EdgeRuleRepository, PhoebeRuleRepository
}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** bbs.cgi の書き込みを受け付ける。リクエストを PostingRequest にしてサービスに渡し、結果を画面にする */
object Posting {

  /**
    * bbs.cgi
    *
    * 投稿を受け付け、結果の画面をフォームの文字コードで返します
    * 規制などによる拒否も画面で表現
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @param resolveUser 投稿者の解決処理（認証が無効な環境で使用）
    * @return Promise(成功 -> 投稿結果の画面 | 失敗 -> エラー)
    */
  def bbscgi(
      request: Request,
      env: WorkerEnv,
      resolveUser: PostingUserResolver.Resolver = PostingUserResolver.unresolved
  ): js.Promise[Response] = {
    val settings = AuthEnv.settings(env)
    val ports = PostingPorts(
      threads = ThreadRepository.store(env),
      settings = BoardRepository.settingsStore(env),
      rules = ModerationRuleRepository.store(env),
      caps = CapRepository.store(env),
      archive = ArchiveIndexRepository.store(env),
      users = () => resolveUser(request, env),
      hasher = WebHasher,
      clock = Clock.system,
      random = Random.system,
      rateLog = PostRateLog.console,
      accounts = settings.map(config =>
        new PostingAccountService(
          new AccountRepository(env),
          new SessionCredentials(config.secret, request.url),
          config.agreementVersion,
          _ => js.Dynamic.global.console.warn("account post recording failed")
        )
      ),
      agents = UserAgentTableRepository.store(env),
      edge = EdgeRuleRepository.store(env),
      phoebe = PhoebeRuleRepository.store(env)
    )
    new PostingService(ports, String.valueOf(env.salt)).createPost(PostingRequest.from(request)).map(outcome =>
      respond(outcome, settings.isDefined)
    ).toJSPromise
  }

  private def respond(outcome: PostingOutcome, authenticated: Boolean): Response = {
    val context = outcome.context
    val charset = if (context.form.isSJIS) "Shift_JIS" else "UTF-8"
    val result = outcome match {
      case PostingOutcome.Rejected(error, rejected, _) => if (authenticated) rejectionHeaders(error, rejected.form.bbs) else Nil
      case _                                           => Seq("x-threadkey" -> context.form.key, "x-resnum" -> context.number.toString)
    }
    MonazillaRenderer.respond(view(outcome, charset), encoding = charset, extra = outcome.headers ++ result)
  }

  /** 投稿処理の結果を画面にする。拒否ならその時点のフォームとホストを出す */
  private def view(outcome: PostingOutcome, charset: String): VdomElement = outcome match {
    case PostingOutcome.Rejected(error, context, _) =>
      PostingErrorView(context.form, context.identity.host, errorMessage(error, context.form.bbs), charset)
    case done => PostingSuccessView(done.context.form, charset)
  }

  /** エラー文の HTML 断片。認証が要る拒否には認証画面へのリンクを添える */
  private def errorMessage(error: PostingError, bbs: String): String = error match {
    case PostingError.Authentication(_) | PostingError.AuthenticationLevel(_) =>
      PostingText.message(error) + "<br><a href=\"/auth/?return=/" + bbs + "/\">認証・登録</a>"
    case _ => PostingText.message(error)
  }

  /** 認証を有効にした環境で拒否したときに付ける追加ヘッダ。ログインと再同意の拒否はモーダルで処理し、Lv 不足の拒否は必要な Lv を返す */
  private[handler] def rejectionHeaders(error: PostingError, bbs: String): Seq[(String, String)] = {
    val authUrl = "/auth/?return=/" + bbs + "/"
    val code = Seq("x-post-error" -> error.code)
    error match {
      case PostingError.Authentication(AuthenticationFailure.LoginRequired | AuthenticationFailure.Account(AccountRejection.Agreement)) =>
        code ++ Seq("x-auth-required" -> "login", "x-auth-url" -> authUrl)
      case PostingError.AuthenticationLevel(required) =>
        code ++ Seq("x-auth-required" -> "level", "x-phoebe-required" -> required.toString, "x-auth-url" -> authUrl)
      case _ => code
    }
  }
}
