package io._3ch.bbs.handler

import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, URL}
import io._3ch.bbs.handler.auth.SessionCookie
import io._3ch.bbs.model.auth.{AdminOperation, AuthContext}
import io._3ch.bbs.model.entity.{Role, SessionType}
import io._3ch.bbs.repository.impl.AuditLogRepository
import io._3ch.bbs.service.auth.SessionService.Resolution
import io._3ch.bbs.service.auth.{AdminAuditService, SessionService}
import io._3ch.bbs.util.AuthCrypto
import io._3ch.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

/**
  * 管理画面を操作する人の権限
  *
  * 権限を付与されたアカウントは、対象の板でその権限の操作だけを行える
  * サーバーの管理者（Basic認証）は、すべての操作を行える
  *
  * @param member 権限を付与されたアカウントのセッション
  * @param isOperator Basic認証に成功したサーバーの管理者か
  * @param audit 管理操作の記録の依存関係
  */
private[handler] final case class AdminAccess(member: Option[AuthContext], isOperator: Boolean, audit: AdminAuditService.Dependencies) {
  import AdminAccess.{Denied, Target}

  /**
    * 管理画面を開けるかを判定します
    *
    * @return 開けるか
    */
  def isAllowed: Boolean = isOperator || member.nonEmpty

  /**
    * 板で権限を行使できるかを判定します
    *
    * board が None の場合は全板の権限が要る
    *
    * @param role 権限
    * @param board 対象の板
    * @return 行使できるか
    */
  def permits(role: Role, board: Option[BoardId]): Boolean = isOperator || member.exists(_.grantsOf(role, board).nonEmpty)

  /**
    * 板の管理画面を閲覧できるかを判定します
    *
    * @param board 板ID
    * @return どれかの権限が板に及ぶか
    */
  def covers(board: BoardId): Boolean = Role.values.exists(permits(_, Some(board)))

  /**
    * 操作の権限を確かめ、操作の前に記録します
    *
    * アカウントの権限を優先し、及ばないときだけサーバーの管理者として扱う
    * 権限が無いか、記録に失敗したらFutureの失敗になるので、操作を行わないこと
    *
    * @param operation 操作
    * @param target 対象
    * @return 操作してよければ成功するFuture
    */
  def authorize(operation: AdminOperation, target: Target): Future[Unit] =
    member.filter(context => target.boards.forall(board => context.grantsOf(operation.role, board).nonEmpty)) match {
      case Some(context) =>
        AdminAuditService.authorize(audit).run(AdminAuditService.Input(
          context,
          operation.role,
          target.boards.headOption.flatten,
          operation.code,
          Some(target.kind),
          Some(target.id),
          target.details
        )).flatMap(allowed => if (allowed) Future.unit else Future.failed(new Denied))
      case None if isOperator =>
        // admin_audits はアカウントが必須なので、サーバーの管理者の操作は Workers Logs に残す
        js.Dynamic.global.console.log(js.JSON.stringify(js.Dynamic.literal(
          event = "admin_operation",
          actor = "operator",
          operation = operation.code,
          targetType = target.kind,
          targetId = target.id
        )))
        Future.unit
      case None => Future.failed(new Denied)
    }
}

/**
  * 管理画面を操作する人の権限の確認
  */
private[handler] object AdminAccess {

  /**
    * 権限が無いか、自サイト以外からの操作
    */
  final class Denied extends Exception("この操作を行う権限がありません。")

  /**
    * 管理操作の対象
    *
    * @param boards 権限が要る板（Noneは特定の板に属さない操作）
    * @param kind 種類
    * @param id ID
    * @param details 監査ログに残す詳細
    */
  final case class Target(boards: Seq[Option[BoardId]], kind: String, id: String, details: Map[String, String] = Map.empty)

  /**
    * Cookieのセッションから、管理の権限を持つアカウントを確かめます
    *
    * 専ブラのセッションと、停止中のアカウントは認めない
    * 確かめられなかったときは、権限が無いものとして扱う
    *
    * @param request リクエスト
    * @param env Workersの実行環境
    * @param isOperator Basic認証に成功したサーバーの管理者か
    * @return 操作する人の権限
    */
  def resolve(request: Request, env: WorkerEnv, isOperator: Boolean): Future[AdminAccess] = {
    val audit = AdminAuditService.Dependencies(AuditLogRepository.add(env)(_), () => AuthCrypto.randomId(), () => js.Date.now().toLong)
    val member = AuthDependencies.from(env).zip(SessionCookie.read(request)).fold(Future.successful(Option.empty[AuthContext])) {
      (auth, cookie) =>
        SessionService.resolve(auth.sessions).run(SessionService.Attempt(Some(cookie), SessionCookie.client(request))).map {
          case Resolution.Active(context)
              if context.sessionType == SessionType.Web && context.isAuthenticated && context.profile.roles.nonEmpty => Some(context)
          case _ => None
        }.recover { case NonFatal(_) =>
          js.Dynamic.global.console.error("""{"event":"admin_session_failed"}""")
          None
        }
    }
    member.map(AdminAccess(_, isOperator, audit))
  }

  /**
    * 自サイトの画面からの要求かを判定します
    *
    * @param request リクエスト
    * @return Originが要求先と一致するか
    */
  def isSameOrigin(request: Request): Boolean =
    Option(request.headers.get("Origin")).contains(new URL(request.url).origin)
}
