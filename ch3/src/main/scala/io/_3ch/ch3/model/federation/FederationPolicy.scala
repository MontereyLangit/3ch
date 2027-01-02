package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.ActorType
import io._3ch.ch3.common.model.BbsSettings
import io._3ch.ch3.common.model.federation.{FederationOptOut, Threadiverse}

/**
  * 外部サーバからの投稿の制限
  *
  * 投稿者のActorごとに数える
  *
  * @param limit 期間内に許す件数
  * @param window 数える期間（ミリ秒）
  */
enum InboundRatePolicy(val limit: Int, val window: Long) {

  /** レス（スレ立てを含む） */
  case Post extends InboundRatePolicy(10, 60000L)

  /** スレ立て（板がフォローしたActorの投稿は数えない） */
  case Thread extends InboundRatePolicy(3, 3600000L)
}

/**
  * 投稿を連合するかの規則
  */
object FederationPolicy {

  /**
    * 配送に使うActorの種類を判定します
    *
    * 名無しの投稿を板の匿名Actorで代理するのは、設定で許可した板に正式登録済みのアカウントが書いたものだけ
    *
    * @param settings スレ設定で上書きした板設定
    * @param mail メール欄
    * @param registered メールかOAuthで登録したアカウントか
    * @param showId ユーザーIDの表示（!id）を指定したか
    * @param cap キャップを付けた投稿か
    * @return Actorの種類（配送しなければNone）
    */
  def authorType(settings: BbsSettings, mail: String, registered: Boolean, showId: Boolean, cap: Boolean): Option[ActorType] =
    if (!Threadiverse.from(settings).delivers || FederationOptOut.isRequested(mail) || !registered || cap) None
    else if (showId) Some(ActorType.Public)
    else Option.when(Threadiverse.allowsAnonymous(settings))(ActorType.BoardAnonymous)

  /**
    * 外部からの投稿を受け付けるかを判定します
    *
    * @param settings スレ設定で上書きした板設定
    * @param post 投稿
    * @return 受け付けるか
    */
  def accepts(settings: BbsSettings, post: RemoteObject): Boolean = {
    val mode = Threadiverse.from(settings)
    mode.receives && !settings.checked("BBS_HEISA") &&
    (mode != Threadiverse.ThreadOnly || post.title.isDefined || post.inReplyTo.isDefined)
  }
}
