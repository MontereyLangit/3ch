package io._3ch.bbs.model.posting.moderation

/**
  * 規制の免除を判定される投稿者
  *
  * @param cap キャップを付けた投稿かどうか
  * @param role 板の権限により、公開名に★を付けた投稿かどうか
  */
final case class BypassPoster(cap: Boolean = false, role: Boolean = false) {

  /**
    * 名前に★が出る投稿かを返します
    *
    * @return ★が出るかどうか
    */
  def isStarred: Boolean = cap || role
}

/** 規制を免除する投稿者の段階（設計書 §7）。value は設定に書く値。★の出る投稿（キャップか、板の権限のある公開名）だけを免除し、★の出ない投稿は権限や認証があっても免除しない */
enum BypassLevel(val value: String) {
  case Admin extends BypassLevel("admin")
  case Staff extends BypassLevel("staff")
  case Privileged extends BypassLevel("privileged")
  case L10 extends BypassLevel("l10")
  case Login extends BypassLevel("login")

  /** 免除するかどうか。admin と staff は誰も免除しない */
  def exempts(poster: BypassPoster): Boolean = this match {
    case Admin | Staff            => false
    case Privileged | L10 | Login => poster.isStarred
  }
}

object BypassLevel {

  /** 指定が無いときや、知らない値のときの段階 */
  val Default: BypassLevel = Privileged

  /** 設定の値を読む。知らない値なら None */
  def parse(value: String): Option[BypassLevel] = values.find(_.value == value.trim)
}
