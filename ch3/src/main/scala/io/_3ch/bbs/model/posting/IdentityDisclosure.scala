package io._3ch.bbs.model.posting

import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey}
import io._3ch.common.model.identity.ShikibetsuMode

/**
  * 書き込む人の地域やAS番号をスレに表示することの事前の告知
  *
  * @param mode スレで使う識別子の表示方式
  * @param value 表示方式の設定値
  */
final case class IdentityDisclosure(mode: ShikibetsuMode, value: String) {

  /**
    * 告知済みを示すCookieの名前と値を返します
    *
    * 表示方式が変われば値も変わり、改めて告知する
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return Cookieの名前と値の組（名前=値）
    */
  def cookie(board: BoardId, key: ThreadKey): String = s"IdNotice_${board.value}_${key.value}=$value"
}

/**
  * 告知が必要かどうかの判定
  */
object IdentityDisclosure {

  /** 識別子の表示方式の設定名 */
  private val Setting = "BBS_ID_SHIKIBETSU"

  /**
    * 告知が必要かを判定します
    *
    * スレの設定で、板とは違う、地域かAS番号をそのまま出す方式にした場合だけ必要とする
    *
    * @param board 板設定
    * @param effective スレ設定で上書きした設定
    * @return 必要な告知
    */
  def required(board: BbsSettings, effective: BbsSettings): Option[IdentityDisclosure] = {
    val value = effective.orElse(Setting, "checked")
    val mode = ShikibetsuMode.parse(value)
    Option.when(mode.exposesConnection && mode != ShikibetsuMode.parse(board.orElse(Setting, "checked")))(IdentityDisclosure(mode, value))
  }
}
