package io._3ch.bbs.model.posting

import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey}
import io._3ch.common.model.identity.SlipMode

/**
  * 書き込む人のAS番号と地域をスレにそのまま表示することの、事前の告知
  */
object IdentityDisclosure {

  /**
    * 告知が必要かを判定します
    *
    * スレの設定で、板とは違ってAS番号と地域をそのまま出す方式（BBS_SLIP=vvvv）にした場合だけ必要とする
    *
    * @param board 板設定
    * @param effective スレ設定で上書きした設定
    * @return 判定結果
    */
  def required(board: BbsSettings, effective: BbsSettings): Boolean =
    SlipMode.from(effective) == SlipMode.Vvvv && SlipMode.from(board) != SlipMode.Vvvv

  /**
    * 告知済みを示すCookieの名前と値を返します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return Cookieの名前と値の組（名前=値）
    */
  def cookie(board: BoardId, key: ThreadKey): String = s"IdNotice_${board.value}_${key.value}=vvvv"
}
