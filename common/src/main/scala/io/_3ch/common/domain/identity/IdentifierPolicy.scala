package io._3ch.common.domain.identity

import io._3ch.common.domain.BbsSettings

/**
  * BBS_SLIP を指定した板の識別子の実効設定
  *
  * @param mode 名前欄のスリップと ID の末尾の方式
  * @param idVisible ID 欄にコアを出すか
  * @param resetSeconds コアの更新周期の秒数
  * @param nicknames 明示した AS ニックネームの一覧
  */
final case class IdentifierPolicy(mode: SlipMode, idVisible: Boolean, resetSeconds: Long, nicknames: Option[AsnNicknamePool])

object IdentifierPolicy {

  /** 更新周期の下限（秒） */
  val MinResetSeconds: Long = 86400

  /** 更新周期の上限（秒） */
  val MaxResetSeconds: Long = 2678400

  /**
    * 板設定から識別子の実効設定を決めます
    *
    * BBS_SLIP が無いか、空・未公開・廃止・知らない語の板は従来の方式なので None
    * BBS_ID は on のときだけコアを出す
    * BBS_ID_RESET は範囲に丸め、整数でなければ下限を使う
    * 不正な BBS_ASN_NICKNAMES は指定なしとして扱う
    *
    * @param board 板設定
    * @param jisX0208 コードポイントが JIS X 0208 の文字かの判定
    * @return 実効設定
    */
  def resolve(board: BbsSettings, jisX0208: Int => Boolean): Option[IdentifierPolicy] = {
    val values = IdentifierSettingsCheck.values(board)
    values.get("BBS_SLIP").flatMap(SlipMode.parse).map { mode =>
      IdentifierPolicy(
        mode,
        values.get("BBS_ID").contains("on"),
        values.get("BBS_ID_RESET").flatMap(_.toLongOption).fold(MinResetSeconds)(_.max(MinResetSeconds).min(MaxResetSeconds)),
        values.get("BBS_ASN_NICKNAMES").flatMap(AsnNicknamePool.parse(_, jisX0208).toOption.flatten)
      )
    }
  }
}
