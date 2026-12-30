package io._3ch.bbs.model.posting

/** スレ立て人の照合値。`ip` は KeyIp の IP キー、`shikibetsu` は識別子、`account` は内部アカウント ID。空の項目は照合に使わない */
final case class ThreadOwner(ip: String, shikibetsu: String, account: String) {

  /** 空でない項目が 1 つでも `poster` と一致するか */
  def matches(poster: ThreadOwner): Boolean =
    same(ip, poster.ip) || same(shikibetsu, poster.shikibetsu) || same(account, poster.account)

  private def same(a: String, b: String): Boolean = a.nonEmpty && a == b
}
