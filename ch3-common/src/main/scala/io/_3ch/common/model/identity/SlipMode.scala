package io._3ch.common.model.identity

import io._3ch.common.model.BbsSettings

/**
  * 名前欄の識別子とID末尾の表示方式（BBS_SLIP）
  *
  * @param tailLength ID末尾の文字数（1文字目はAS、2文字目は地域から作る）
  */
enum SlipMode(val tailLength: Int) {

  /** 識別子もID末尾も出さない（none） */
  case Hidden extends SlipMode(0)

  /** ID末尾1文字だけを出す（checked） */
  case Checked extends SlipMode(1)

  /** ID末尾2文字だけを出す（verbose） */
  case Verbose extends SlipMode(2)

  /** ニックネームを出し、登録ユーザーでなければ16桁の識別子を加える（vvv） */
  case Vvv extends SlipMode(2)

  /** ニックネームと、AS番号・地域をそのまま出す（vvvv） */
  case Vvvv extends SlipMode(2)

  /** ニックネームとKOROKOROを出す（vvvvv） */
  case Vvvvv extends SlipMode(2)
}

/**
  * BBS_SLIPの読み取り
  */
object SlipMode {

  /**
    * 設定から表示方式を読み取ります
    *
    * 未設定と知らない値はVvv
    *
    * @param settings 板設定かスレ設定
    * @return 表示方式
    */
  def from(settings: BbsSettings): SlipMode = settings.orElse("BBS_SLIP", "vvv") match {
    case "none" | "off" => Hidden
    case "checked"      => Checked
    case "verbose"      => Verbose
    case "vvvv"         => Vvvv
    case "vvvvv"        => Vvvvv
    case _              => Vvv
  }
}
