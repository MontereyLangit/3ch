package io._3ch.ch3.model.auth

import io._3ch.ch3.model.entity.{Account, AccountAuthState, AccountRole, AccountStatus, Role, Session, SessionType}
import io._3ch.ch3.common.model.BoardId

/**
  * 認証の要求元
  *
  * IPv6のipは [[io._3ch.ch3.model.posting.KeyIp.canonical]] で展開した形
  *
  * @param ip 接続元IP
  * @param userAgent User-Agent
  */
final case class AuthClient(ip: String, userAgent: String)

/**
  * アカウントと、認証・認可の判断に使う情報
  *
  * @param account アカウント
  * @param state 持っている認証手段
  * @param roles 付与された権限
  */
final case class AccountProfile(account: Account, state: AccountAuthState, roles: Vector[AccountRole]) {

  /**
    * 停止も削除もされていないかを判定します
    *
    * @return 利用できるか
    */
  def isActive: Boolean = account.status == AccountStatus.Active
}

/**
  * サーバー側で確かめたセッションとアカウント
  *
  * セッションがあることと、アカウントが認証済みであることは別なので、認証が必要な処理では [[isAuthenticated]] を見ること
  * 内部アカウントIDなどは画面やislandに出さず、ログを除く外部にも出さないこと
  *
  * @param profile アカウント
  * @param session セッション
  */
final case class AuthContext(profile: AccountProfile, session: Session) {

  /**
    * 内部アカウントIDを返します
    *
    * @return 内部アカウントID
    */
  def accountId: String = profile.account.id

  /**
    * 現在のLvを返します
    *
    * @return Lv（0～10）
    */
  def lv: Int = profile.account.lv

  /**
    * アカウントの状態を返します
    *
    * Active以外は規制中
    *
    * @return アカウントの状態
    */
  def status: AccountStatus = profile.account.status

  /**
    * セッションの種類を返します
    *
    * @return セッションの種類
    */
  def sessionType: SessionType = session.`type`

  /**
    * 認証手段を1つでも持つかを判定します
    *
    * 未認証の専ブラのセッションではfalse
    *
    * @return 認証済みか
    */
  def isAuthenticated: Boolean = !profile.state.isUnauthenticated

  /**
    * メールかOAuthで正式に登録しているかを判定します
    *
    * @return 正式登録済みか
    */
  def isRegistered: Boolean = profile.state.isRegistered

  /**
    * 板で行使できる権限を求めます
    *
    * 利用できないアカウントでは空
    *
    * @param board 板ID
    * @return 権限
    */
  def rolesOn(board: BoardId): Vector[Role] =
    if (profile.isActive) profile.roles.filter(_.covers(board)).map(_.rolesId).distinct else Vector.empty

  /**
    * 行使できる権限の付与を求めます
    *
    * 利用できないアカウントでは空
    * 特定の板に属さない操作ではboardをNoneにし、全板の権限だけを当てはめる
    *
    * @param role 権限
    * @param board 対象の板
    * @return 権限の付与
    */
  def grantsOf(role: Role, board: Option[BoardId]): Vector[AccountRole] =
    if (profile.isActive)
      profile.roles.filter(granted => granted.rolesId == role && board.fold(granted.targetBoards.isEmpty)(granted.covers))
    else Vector.empty
}
