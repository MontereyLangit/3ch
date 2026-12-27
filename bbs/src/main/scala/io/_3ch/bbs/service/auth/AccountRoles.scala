package io._3ch.bbs.service.auth

import io._3ch.bbs.service.auth.ports.{AccountRoleStore, AuthenticationKeys}
import io._3ch.common.domain.account.{AccountDescription, AccountIndexKind, Roles}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * アカウントの役割管理サービス
  *
  * adminを持つアカウントをadmin索引に登録し、役割と索引の整合を維持
  *
  * @param accounts アカウント役割ストア
  * @param keys 索引キーの生成ポート
  */
final class AccountRoles(accounts: AccountRoleStore, keys: AuthenticationKeys) {

  /** admin索引の種別コード */
  private val kind = AccountIndexKind.Admin.code

  private def hash(aid: String): Future[String] =
    keys.index(kind, aid).map(_.getOrElse(throw AuthServiceException(AuthServiceFailure.Unavailable)))

  /**
    * アカウントの役割を置き換え、adminの有無を索引に反映します
    *
    * 操作の可否はAccount DOが操作者の現在の役割に基づいて判定
    * adminの付与時は、先に索引へ登録してから役割を更新
    * adminの解除時は、先に索引の確保を外してから役割を更新し、更新に失敗した場合は確保を復元
    * 最後のadminの解除は拒否
    * 拒否や障害はFutureの失敗
    *
    * @param actor 操作者のアカウント
    * @param target 対象のアカウントID
    * @param next 置き換え後の役割
    * @param now 現在時刻（秒）
    * @return 更新処理の完了
    */
  def assign(actor: AccountDescription, target: String, next: Roles, now: Double): Future[Unit] = hash(target).flatMap { key =>
    if (next.admin) grant(key, actor, target, next, now) else strip(key, actor, target, next, now)
  }

  private def grant(key: String, actor: AccountDescription, target: String, next: Roles, now: Double): Future[Unit] =
    listed(key, target, now).flatMap(_ => accounts.setRoles(target, next, actor.aid, now)).recoverWith { case NonFatal(error) =>
      accounts.isAdmin(target, now).transformWith {
        case scala.util.Success(false) =>
          accounts.remove(kind, key, target).recover { case NonFatal(_) => () }.flatMap(_ => Future.failed(error))
        case _ => Future.failed(error)
      }
    }

  private def strip(key: String, actor: AccountDescription, target: String, next: Roles, now: Double): Future[Unit] =
    accounts.isAdmin(target, now).flatMap {
      case false =>
        accounts.setRoles(target, next, actor.aid, now).flatMap(_ => accounts.remove(kind, key, target).recover { case NonFatal(_) => () })
      case true => accounts.surrender(key, target, now).flatMap { _ =>
          accounts.setRoles(target, next, actor.aid, now).recoverWith { case NonFatal(error) =>
            accounts.isAdmin(target, now).flatMap(admin => if (admin) listed(key, target, now) else Future.unit).recover {
              case NonFatal(_) => ()
            }
              .flatMap(_ => Future.failed(error))
          }
        }
    }

  /**
    * 索引に確定済みの状態で登録します
    *
    * 同じ所有者の予約か確定がすでにある場合は確定だけを行う
    */
  private def listed(key: String, aid: String, now: Double): Future[Unit] =
    accounts.reserve(kind, key, aid, now).flatMap(_ => accounts.confirm(kind, key, aid, now))

  /**
    * アカウントを初回の管理者に設定します
    *
    * 有効なadminがいない場合か、非常用期間中に限り設定可能
    * 途中で失敗した場合はadminの有無を再確認し、adminなら索引の予約を確定、adminでなければ予約を削除
    * 再確認にも失敗した場合は予約を維持
    * 拒否や障害はFutureの失敗
    *
    * @param aid 対象のアカウントID
    * @param now 現在時刻（秒）
    * @param breakGlass 非常用期間かどうか
    * @return 設定処理の完了
    */
  def claimFirstAdmin(aid: String, now: Double, breakGlass: Boolean): Future[Unit] = hash(aid).flatMap { key =>
    accounts.claimFirstAdmin(key, aid, now, breakGlass).flatMap { _ =>
      (for {
        _ <- accounts.grantFirstAdmin(key, aid, now)
        _ <- accounts.confirm(kind, key, aid, now)
      } yield ()).recoverWith { case NonFatal(error) => reconcile(key, aid, now, error) }
    }
  }

  private def reconcile(key: String, aid: String, now: Double, error: Throwable): Future[Unit] =
    accounts.isAdmin(aid, now).transformWith {
      case scala.util.Success(true)  => accounts.confirm(kind, key, aid, now).recoverWith { case NonFatal(_) => Future.failed(error) }
      case scala.util.Success(false) =>
        accounts.remove(kind, key, aid).recover { case NonFatal(_) => () }.flatMap(_ => Future.failed(error))
      case scala.util.Failure(_) => Future.failed(error)
    }
}
