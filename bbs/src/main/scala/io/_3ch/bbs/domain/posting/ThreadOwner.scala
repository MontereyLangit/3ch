package io._3ch.bbs.domain.posting

/** スレ立て人の記録。`ip` と `account` は SHA-256 でハッシュした値、`shikibetsu` は識別子そのまま。照合に使うのは `account` だけ */
final case class ThreadOwner(ip: String, shikibetsu: String, account: String) {

  /** アカウントの照合値が一致するか。空の値は一致させず、IP と識別子は見ない */
  def ownedBy(accountHash: String): Boolean = same(account, accountHash)

  private def same(a: String, b: String): Boolean = a.nonEmpty && a == b
}
