package io._3ch.bbs.domain.posting.moderation

/** 規制の免除を判定される投稿者。cap はキャップを付けた投稿（★）かどうか */
final case class BypassPoster(cap: Boolean = false)

/** 規制を免除する投稿者の段階（設計書 §7）。value は設定に書く値。アカウントの役割と認証による免除は無く、キャップを付けた投稿だけを免除する */
enum BypassLevel(val value: String) {
  case Admin extends BypassLevel("admin")
  case Staff extends BypassLevel("staff")
  case Privileged extends BypassLevel("privileged")
  case L10 extends BypassLevel("l10")
  case Login extends BypassLevel("login")

  /** 免除するかどうか。admin と staff は誰も免除しない */
  def exempts(poster: BypassPoster): Boolean = this match {
    case Admin | Staff            => false
    case Privileged | L10 | Login => poster.cap
  }
}

object BypassLevel {

  /** 指定が無いときや、知らない値のときの段階 */
  val Default: BypassLevel = Privileged

  /** 設定の値を読む。知らない値なら None */
  def parse(value: String): Option[BypassLevel] = values.find(_.value == value.trim)
}
