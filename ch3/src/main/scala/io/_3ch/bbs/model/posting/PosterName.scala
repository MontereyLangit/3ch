package io._3ch.bbs.model.posting

import io._3ch.bbs.model.posting.moderation.BypassPoster
import io._3ch.common.model.posting.NameField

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

  /**
    * 規制を免除するかの判定に使う投稿者の情報を返します
    *
    * @param name 名前欄
    * @return 免除の判定に使う投稿者の情報
    */
  def bypass(name: String): BypassPoster = BypassPoster(cap = shikibetsu(name) == CapShikibetsu)
}
