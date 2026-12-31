package io._3ch.common.model.posting

import io._3ch.common.model.BbsSettings

/**
  * 本文の先頭に書く、スレ設定を変えるコマンド
  */
enum ThreadSettingCommand {

  /**
    * !バルサン
    *
    * 最低 Lv を3に上げる
    */
  case Balsan

  /**
    * !SETTING:name=value（旧形式は !SETTING:name:value）
    *
    * @param name 設定名
    * @param value 設定値（空なら板の値を空で上書きする）
    */
  case Setting(name: String, value: String)
}

/**
  * スレ設定を変えるコマンドの読み取りと適用
  */
object ThreadSettingCommand {

  /** 最低 Lv の設定名 */
  private val Phoebe = "BBS_PHOEBE"

  /** 名無しの名前の設定名 */
  private val Noname = "BBS_NONAME_NAME"

  /** !バルサン が求める最低 Lv */
  private val BalsanLevel = 3

  /** !SETTING の行の始まり */
  private val SettingPrefix = "!SETTING:"

  private val BalsanLine = "!バルサン(?: .*)?".r
  private val SettingLine = (SettingPrefix + "([A-Za-z0-9_]+)[=:](.*)").r

  /**
    * 本文の先頭に続くコマンドの行を読み取ります
    *
    * コマンドでない行があれば、そこで読み終える
    * 書式か値が不正な !SETTING の行が1つでもあれば、すべて無効にする
    *
    * @param message 整形済みの本文
    * @return 書かれた順のコマンド（無ければ空）
    */
  def parse(message: String): List[ThreadSettingCommand] = {
    val lines = message.split("<br>|\n").toList.takeWhile(line => line.startsWith(SettingPrefix) || BalsanLine.matches(line))
    val commands = lines.map(read)
    if (commands.forall(_.isDefined)) commands.flatten else Nil
  }

  /**
    * コマンドを書かれた順にスレ設定へ適用します
    *
    * 同じ設定名が複数あれば後の値を使う
    * !バルサン は現在の最低 Lv が3以上なら変えない
    *
    * @param commands コマンド
    * @param settings 現在のスレ設定
    * @param boardLevel スレ設定に有効な最低 Lv が無い場合の現在値
    * @return 適用後のスレ設定
    */
  def applyTo(commands: List[ThreadSettingCommand], settings: BbsSettings, boardLevel: Int): BbsSettings =
    commands.foldLeft(settings) {
      case (current, Setting(name, value)) => current.updated(name, value)
      case (current, Balsan)               =>
        val now = current.get(Phoebe).flatMap(level).getOrElse(boardLevel)
        if (now >= BalsanLevel) current else current.updated(Phoebe, BalsanLevel.toString)
    }

  private def read(line: String): Option[ThreadSettingCommand] = line match {
    case SettingLine(name, value) => normalize(name, value.trim).map(Setting(name, _))
    case BalsanLine()             => Some(Balsan)
    case _                        => None
  }

  /**
    * 設定値を保存する形にします
    *
    * 最低 Lv は0〜10だけを受け付け、空白より後は読まない
    * 名無しの名前には、名前欄と同じ ★ と ◆ の規則を使う（キャップやトリップの偽装を防ぐため）
    */
  private def normalize(name: String, value: String): Option[String] = name match {
    case Phoebe => level(value.takeWhile(_ != ' ')).map(_.toString)
    case Noname => Option.when(!CharReferences.hasNameMark(value))(value.replace("★", "☆").replace("◆", "◇"))
    case _      => Some(value)
  }

  private def level(value: String): Option[Int] =
    Option.when(value.matches("[0-9]{1,2}"))(value.toInt).filter(_ <= 10)
}
