package io._3ch.bbs.model.posting

/**
  * スレ主の照合値
  *
  * 空の項目は照合に使わない
  *
  * @param ip KeyIpのIPキー
  * @param shikibetsu 識別子
  * @param account 内部アカウントID
  */
final case class ThreadOwner(ip: String, shikibetsu: String, account: String) {

  /**
    * 投稿者がスレ主かを判定します
    *
    * 空でない項目が1つでも一致すればスレ主とみなす
    *
    * @param poster 投稿者の照合値
    * @return 判定結果
    */
  def matches(poster: ThreadOwner): Boolean =
    same(ip, poster.ip) || same(shikibetsu, poster.shikibetsu) || same(account, poster.account)

  private def same(a: String, b: String): Boolean = a.nonEmpty && a == b
}
