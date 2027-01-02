package io._3ch.ch3.model.posting

import io._3ch.ch3.model.posting.moderation.BypassPoster
import io._3ch.ch3.common.model.posting.NameField

/**
  * 保存した名前欄から読み取る投稿者の情報
  */
object PosterName {

  /** キャップを付けた投稿の識別子 */
  val CapShikibetsu: String = "★"

  /**
    * 名前欄の識別子を返します
    *
    * @param name 名前欄（スレ主の印を含む）
    * @return 識別子（無ければ空文字列）
    */
  def shikibetsu(name: String): String = NameField.shikibetsu(name.stripSuffix(NusiMark.suffix)).getOrElse("")

  /** 板の権限により公開投稿の名前に付ける印。名前に使われた < と ★ は置き換え済みなので、投稿者は偽装できない */
  val RoleMark: String = " ★"

  private val RoleName = (RoleMark + "(?: </b>\\([^<]*\\)<b>)?$").r

  /** 地域・回線・端末から作った16桁の識別子（BBS_SLIP=vvv） */
  private val Comparable = "(?:^|.* )([A-Za-z0-9+/]{2}-[0-9a-f]{16})$".r

  /**
    * 名前欄の識別子のうち、連投規制で同じ投稿者とみなせる部分を返します
    *
    * ニックネーム、AS番号、地域、KOROKOROは別人でも一致しやすいため使わない
    *
    * @param name 名前欄（スレ主の印を含む）
    * @return 16桁の識別子（無ければ空文字列）
    */
  def comparable(name: String): String = shikibetsu(name) match {
    case Comparable(value) => value
    case _                 => ""
  }

  /**
    * 規制を免除するかの判定に使う投稿者の情報を返します
    *
    * @param name 名前欄
    * @return 免除の判定に使う投稿者の情報
    */
  def bypass(name: String): BypassPoster =
    BypassPoster(cap = shikibetsu(name) == CapShikibetsu, role = RoleName.findFirstIn(name.stripSuffix(NusiMark.suffix)).isDefined)
}
