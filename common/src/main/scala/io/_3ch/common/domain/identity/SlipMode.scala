package io._3ch.common.domain.identity

/**
  * BBS_SLIP の公開済みの方式
  *
  * 方式の間に強さの順序は持たない
  */
enum SlipMode(val value: String) {
  case Off extends SlipMode("off")
  case Checked extends SlipMode("checked")
  case Vvv extends SlipMode("vvv")
  case Vvvvv extends SlipMode("vvvvv")

  /** ID の末尾の桁数 */
  def suffixLength: Int = this match {
    case SlipMode.Off                  => 0
    case SlipMode.Checked              => 1
    case SlipMode.Vvv | SlipMode.Vvvvv => 2
  }
}

object SlipMode {

  /** 未公開の語 */
  val Unreleased: Set[String] = Set("vvvv", "vvvvvv")

  /** 廃止した語 */
  val Retired: Set[String] = Set("1", "2")

  /**
    * 設定値を方式として読みます
    *
    * @param value BBS_SLIP の値
    * @return 方式
    */
  def parse(value: String): Option[SlipMode] = SlipMode.values.find(_.value == value)
}
