package io._3ch.bbs.service.auth.ports

import io._3ch.bbs.domain.account.AccountStoreException
import io._3ch.common.domain.account.Roles
import scala.concurrent.Future

/**
  * アカウント役割ストア
  *
  * 拒否はAccountStoreExceptionによるFutureの失敗で表現
  */
trait AccountRoleStore {

  /**
    * アカウントの役割を置き換えます
    *
    * 操作の可否は、操作者の現在の役割に基づいて判定
    *
    * @param aid アカウントID
    * @param roles 置き換え後の役割
    * @param actorAid 操作者のアカウントID
    * @param now 現在時刻（秒）
    * @return 更新処理の完了
    */
  def setRoles(aid: String, roles: Roles, actorAid: String, now: Double): Future[Unit]

  /**
    * 初回の管理者としてadminの役割を付与します
    *
    * admin索引に対象アカウントの確保がない場合は拒否
    *
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @return 付与処理の完了
    */
  def grantFirstAdmin(hash: String, aid: String, now: Double): Future[Unit]

  /**
    * 利用可能なadminかどうかを判定します
    *
    * 凍結中または退会済みのアカウントは対象外
    *
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @return 利用可能なadminかどうか
    */
  def isAdmin(aid: String, now: Double): Future[Boolean]

  /**
    * アカウントの確保をadmin索引から外します
    *
    * ほかに利用可能なadminがいない場合は拒否
    *
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @return 索引の更新処理の完了
    */
  def surrender(hash: String, aid: String, now: Double): Future[Unit]

  /**
    * 初回の管理者をadmin索引で予約します
    *
    * 有効なadminか他人の予約がある場合は、非常用期間を除いて拒否
    *
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @param breakGlass 非常用期間かどうか
    * @return 予約処理の完了
    */
  def claimFirstAdmin(hash: String, aid: String, now: Double, breakGlass: Boolean): Future[Unit]

  /**
    * 索引の値を予約します
    *
    * 確定済みの値と、期限内の予約がある値は予約不可
    *
    * @param kind 索引の種別コード
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @param tokenId 専ブラキーのID（token索引でのみ指定）
    * @return 予約できたかどうか
    */
  def reserve(kind: String, hash: String, aid: String, now: Double, tokenId: Option[String] = None): Future[Boolean]

  /**
    * 予約した索引の値を確定します
    *
    * 所有者が異なる場合は拒否
    *
    * @param kind 索引の種別コード
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @param now 現在時刻（秒）
    * @return 確定処理の完了
    */
  def confirm(kind: String, hash: String, aid: String, now: Double): Future[Unit]

  /**
    * 索引から値を削除します
    *
    * 所有者が異なる場合と、確定済みのuidまたはcapの場合は拒否
    * 値が存在しない場合は正常終了
    *
    * @param kind 索引の種別コード
    * @param hash 索引キー（HMAC）
    * @param aid アカウントID
    * @return 削除処理の完了
    */
  def remove(kind: String, hash: String, aid: String): Future[Unit]
}
