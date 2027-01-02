package io._3ch.ch3.model.posting

/**
  * スレ主の照合値
  *
  * 旧データのIPキーと識別子は権限判定に使わない
  *
  * @param ip KeyIpのIPキー
  * @param shikibetsu 識別子
  * @param account 内部アカウントID
  */
final case class ThreadOwner(ip: String, shikibetsu: String, account: String) {

  /**
    * 投稿者がスレ主かを判定します
    *
    * PHOEBEの内部アカウントIDが両者にあり一致する場合のみスレ主とみなす
    *
    * @param poster 投稿者の照合値
    * @return 判定結果
    */
  def matches(poster: ThreadOwner): Boolean =
    account.trim.nonEmpty && account == poster.account
}
