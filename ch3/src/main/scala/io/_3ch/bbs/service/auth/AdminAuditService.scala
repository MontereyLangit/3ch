package io._3ch.bbs.service.auth

import cats.data.Kleisli
import io._3ch.bbs.model.auth.AuthContext
import io._3ch.bbs.model.entity.{AccountRole, AdminAudit, Role}
import io._3ch.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 管理操作の権限の確認と監査サービス
  */
object AdminAuditService {

  /**
    * 依存関係
    *
    * @param addAudit 管理操作の記録の追加。失敗したら管理操作も行わない
    * @param newId IDの生成
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(addAudit: AdminAudit => Future[Unit], newId: () => String, nowMillis: () => Long)

  /**
    * 管理操作の入力
    *
    * @param context 操作する人のセッション
    * @param role 操作に要る権限
    * @param board 対象の板。特定の板に属さない操作ならNoneで、全板の権限が要る
    * @param operation 操作の名前
    * @param targetType 対象の種類
    * @param targetId 対象のID
    * @param details 詳細。認証情報を入れないこと
    */
  final case class Input(
      context: AuthContext,
      role: Role,
      board: Option[BoardId],
      operation: String,
      targetType: Option[String],
      targetId: Option[String],
      details: Map[String, String]
  )

  /**
    * 権限を確かめ、行使した権限と一緒に操作を記録します
    *
    * 記録の無い操作が残らないように、操作の前に呼ぶ
    * 記録に失敗したらFutureの失敗になるので、操作を行わないこと
    *
    * @param deps 依存関係
    * @return 入力から、操作してよいか（権限が無ければfalse）へのKleisli射
    */
  def authorize(deps: Dependencies): Kleisli[Future, Input, Boolean] = Kleisli { input =>
    val profile = input.context.profile
    val exercised = profile.roles.filter { granted =>
      granted.rolesId == input.role && input.board.fold(granted.targetBoards.isEmpty)(granted.covers)
    }
    if (exercised.isEmpty || !profile.isActive) Future.successful(false)
    else deps.addAudit(AdminAudit(
      deps.newId(),
      input.context.accountId,
      AuditDetails.toJsonArray(exercised.map(describe)),
      input.operation,
      input.targetType,
      input.targetId,
      AuditDetails.toJson(input.details),
      deps.nowMillis()
    )).map(_ => true)
  }

  /**
    * 行使した権限と範囲の写し
    *
    * 対象が全板なら * にする
    */
  private def describe(role: AccountRole): Seq[(String, String)] =
    Seq("role" -> role.rolesId.code, "boards" -> (if (role.targetBoards.isEmpty) "*" else role.targetBoards.map(_.value).mkString(",")))
}
