package io._3ch.common.model.identity

/** 識別子の表示方式（BBS_ID_SHIKIBETSU の値） */
enum ShikibetsuMode {
  case Checked, Raw, Ken, City, As, Hidden

  /**
    * 地域かAS番号をハッシュにせずそのまま表示するかを返します
    *
    * @return そのまま表示するかどうか
    */
  def exposesConnection: Boolean = this match {
    case Raw | Ken | City | As => true
    case Checked | Hidden      => false
  }
}

object ShikibetsuMode {

  /** 設定値を読む。知らない値は Hidden */
  def parse(value: String): ShikibetsuMode = value match {
    case "checked" => ShikibetsuMode.Checked
    case "raw"     => ShikibetsuMode.Raw
    case "ken"     => ShikibetsuMode.Ken
    case "city"    => ShikibetsuMode.City
    case "as"      => ShikibetsuMode.As
    case _         => ShikibetsuMode.Hidden
  }
}
