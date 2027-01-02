package io._3ch.ch3.service.auth

import cats.data.Kleisli
import io._3ch.ch3.model.auth.{AdminOperation, AuthContext}
import io._3ch.ch3.model.entity.{Role, SessionType}
import io._3ch.ch3.service.auth.SessionService.Resolution
import io._3ch.ch3.common.model.BoardId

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
final case class AdminAccess(member: Option[AuthContext], isOperator: Boolean, audit: AdminAuditService.Dependencies) {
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
object AdminAccess {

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
    * 依存関係
    *
    * @param sessions セッションの依存関係（認証を使えない環境ではNone）
    * @param audit 管理操作の記録の依存関係
    */
  final case class Dependencies(sessions: Option[SessionService.Dependencies], audit: AdminAuditService.Dependencies)

  /**
    * 権限の確認の入力
    *
    * @param attempt セッションのCookieと要求元
    * @param isOperator Basic認証に成功したサーバーの管理者フラグ
    */
  final case class Input(attempt: SessionService.Attempt, isOperator: Boolean)

  /**
    * Cookieのセッションから、管理の権限を持つアカウントを確かめます
    *
    * 専ブラのセッションと、停止中のアカウントは認めない
    * 確かめられなかったときは、権限が無いものとして扱う
    *
    * @param deps 依存関係
    * @return 入力から操作する人の権限へのKleisli射
    */
  def resolve(deps: Dependencies): Kleisli[Future, Input, AdminAccess] = Kleisli { input =>
    deps.sessions.fold(Future.successful(Option.empty[AuthContext])) { sessions =>
      SessionService.resolve(sessions).run(input.attempt).map {
        case Resolution.Active(context)
            if context.sessionType == SessionType.Web && context.isAuthenticated && context.profile.roles.nonEmpty => Some(context)
        case _ => None
      }.recover { case NonFatal(_) =>
        js.Dynamic.global.console.error("""{"event":"admin_session_failed"}""")
        None
      }
    }.map(AdminAccess(_, input.isOperator, deps.audit))
  }
}
