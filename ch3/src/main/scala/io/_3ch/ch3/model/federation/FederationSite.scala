package io._3ch.ch3.model.federation

import io._3ch.ch3.common.model.{BoardId, ThreadKey}

/**
  * このサイトのActivityPubのURI
  *
  * 要求のホスト名によらず、設定した正規のオリジンから作る
  *
  * @param origin オリジン（https、末尾の / は無し）
  */
final case class FederationSite private (origin: String) {

  /** アカウント名と署名に使うホスト名 */
  val host: String = origin.stripPrefix(FederationSite.Scheme)

  /** 全Actorに共通のinboxのURL */
  val sharedInbox: String = s"$origin/ap/inbox/"

  /**
    * ActorのURIを返します
    *
    * @param username ユーザー名
    * @return Actor URI
    */
  def actor(username: String): String = s"$origin/ap/actors/$username/"

  /**
    * レスのObject IDを返します
    *
    * @param board 投稿した時点の板ID
    * @param key 投稿した時点のスレッドキー
    * @param resNo レス番号
    * @return Object ID
    */
  def post(board: BoardId, key: ThreadKey, resNo: Int): String = s"$origin/ap/objects/${board.value}/${key.value}/$resNo/"

  /**
    * スレッドを表示するURLを返します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return スレッドのURL
    */
  def thread(board: BoardId, key: ThreadKey): String = s"$origin/test/read.cgi/${board.value}/${key.value}/"

  /**
    * ActivityのIDを返します
    *
    * @param id 推測できないID
    * @return Activity ID
    */
  def activity(id: String): String = s"$origin/ap/activities/$id/"

  /**
    * このサイトのURIかを判定します
    *
    * @param uri URI
    * @return このサイトのURIか
    */
  def owns(uri: String): Boolean = RemoteUrl.host(uri).contains(host)
}

object FederationSite {
  private val Scheme = "https://"

  /**
    * 設定したオリジンを読みます
    *
    * @param text オリジン
    * @return サイト（httpsのオリジンでなければNone）
    */
  def parse(text: String): Option[FederationSite] =
    Option.when(text.matches("https://[a-z0-9.-]+(?::[0-9]{1,5})?"))(FederationSite(text))
}
