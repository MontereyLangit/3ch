package io._3ch.common.model.posting

/**
  * 本文の先頭に書くスレ Lv の指定
  *
  * !バルサン は Lv3 を求める
  * !SETTING:BBS_PHOEBE=n（または :n）は Lv n を求める
  */
enum PhoebeCommand {
  case Balsan

  /**
    * !SETTING:BBS_PHOEBE の指定
    *
    * @param value 求める Lv
    */
  case Setting(value: Int)

  /**
    * 求める Lv を返します
    *
    * @return 求める Lv
    */
  def level: Int = this match {
    case Balsan     => 3
    case Setting(n) => n
  }

  /**
    * スレ設定への書き込み要求を作ります
    *
    * スレ立て人でも staff でもなければ None
    * 求める Lv か lv が 0〜10 の範囲外でも None
    * Lv を下げてよいのは staff の !SETTING だけ
    * staff 以外が求められる Lv は自分の Lv（lv）まで
    *
    * @param owner スレ立て人かどうか
    * @param staff staff かどうか
    * @param boardLevel スレ設定に値が無い場合の現在値
    * @param lv 書き込む人の Lv
    * @return 書き込み要求
    */
  def request(owner: Boolean, staff: Boolean, boardLevel: Int, lv: Int): Option[ThreadPhoebeRequest] =
    Option.when((owner || staff) && level >= 0 && level <= 10 && lv >= 0 && lv <= 10)(ThreadPhoebeRequest(
      if (staff) level else math.min(level, lv),
      lower = staff && this != Balsan,
      boardLevel
    ))
}

/**
  * 本文からのスレ Lv 指定の読み取り
  */
object PhoebeCommand {

  /** !バルサン の指定の文字列 */
  private val BalsanText = "!バルサン"

  /** !SETTING の指定の、値より前の文字列 */
  private val SettingText = "!SETTING:BBS_PHOEBE"

  /**
    * 本文の先頭にあるコマンドを読み取ります
    *
    * コマンドの直後は、本文の終わり、空白、改行のいずれかであること
    * 0〜10 以外の n は読まない
    *
    * @param message 本文
    * @return コマンド
    */
  def parse(message: String): Option[PhoebeCommand] = {
    def ended(rest: String): Boolean = rest.isEmpty || rest.head == ' ' || rest.head == '\n' || rest.startsWith("<br>")
    if (message.startsWith(BalsanText) && ended(message.drop(BalsanText.length))) Some(Balsan)
    else if (message.startsWith(SettingText + "=") || message.startsWith(SettingText + ":")) {
      val rest = message.drop(SettingText.length + 1)
      val digits = rest.takeWhile(c => c >= '0' && c <= '9')
      Option.when(
        digits.nonEmpty && digits.length <= 2 && digits.toInt <= 10 && ended(rest.drop(digits.length))
      )(Setting(digits.toInt))
    } else None
  }
}

/**
  * スレ設定の BBS_PHOEBE を書き換える要求
  *
  * @param level 書き込む Lv
  * @param lower Lv を下げてよいかどうか
  * @param boardLevel スレ設定に値が無い場合の現在値
  */
final case class ThreadPhoebeRequest(level: Int, lower: Boolean, boardLevel: Int) {

  /**
    * スレ設定の現在の値から、書き込む値を決めます
    *
    * Some になるのは、上げる場合と、下げてよい要求で下げる場合だけ
    * 現在の値が無いか不正なら boardLevel を現在値にする
    *
    * @param threadValue スレ設定の現在の値
    * @return 書き込む値
    */
  def next(threadValue: Option[String]): Option[Int] = {
    val current = threadValue.flatMap(_.toIntOption).filter(n => n >= 0 && n <= 10).getOrElse(boardLevel)
    Option.when(level >= 0 && level <= 10 && (level > current || (lower && level < current)))(level)
  }
}
