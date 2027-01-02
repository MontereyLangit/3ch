package io._3ch.ch3.common.model.posting

import io._3ch.ch3.common.model.BbsSettings

import scala.annotation.tailrec

/**
  * 本文の先頭に書く、スレッドへのコマンド
  */
enum ThreadCommand {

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

  /**
    * !idchange
    *
    * 同じ人のIDをスレッドごとに変える
    */
  case IdChange

  /**
    * !stop
    *
    * スレッドを停止する。停止中なら停止を解除する
    */
  case Stop

  /**
    * !add
    *
    * >>1の末尾に文を足す
    *
    * @param text 足す文（整形済み。改行は <br>）
    */
  case Add(text: String)
}

/**
  * スレッドへのコマンドの読み取りと、スレ設定への適用
  */
object ThreadCommand {

  /** 最低 Lv の設定名 */
  private val Phoebe = "BBS_PHOEBE"

  /** 名無しの名前の設定名 */
  private val Noname = "BBS_NONAME_NAME"

  /** !バルサン が求める最低 Lv */
  private val BalsanLevel = 3

  /** !SETTING の行の始まり */
  private val SettingPrefix = "!SETTING:"

  /** IDをスレッドごとに変える設定名（値は checked） */
  val IdChangeSetting: String = "BBS_IDCHANGE"

  private val BalsanLine = "!バルサン(?: .*)?".r
  private val IdChangeLine = "!idchange(?: .*)?".r
  private val StopLine = "!stop(?: .*)?".r
  private val AddLine = "!add(?: (.*))?".r
  private val SettingLine = (SettingPrefix + "([A-Za-z0-9_]+)[=:](.*)").r

  /**
    * 本文の先頭に続くコマンドの行を読み取ります
    *
    * コマンドでない行があれば、そこで読み終える
    * !add は続く行も含めた本文の残りすべてを足す文にする
    * 書式か値が不正な !SETTING の行か、文の無い !add が1つでもあれば、すべて無効にする
    *
    * @param message 整形済みの本文
    * @return 書かれた順のコマンド（無ければ空）
    */
  def parse(message: String): List[ThreadCommand] = {
    @tailrec
    def loop(lines: List[String], commands: List[ThreadCommand]): List[ThreadCommand] = lines match {
      case AddLine(first) :: rest =>
        val text = (Option(first).toList ++ rest).mkString("<br>").replaceAll("^(?:\\s|<br>)+|(?:\\s|<br>)+$", "")
        if (text.isEmpty) Nil else (Add(text) :: commands).reverse
      case line :: rest if isCommand(line) =>
        read(line) match {
          case Some(command) => loop(rest, command :: commands)
          case None          => Nil
        }
      case _ => commands.reverse
    }
    loop(message.split("<br>|\n").toList, Nil)
  }

  /**
    * コマンドを書かれた順にスレ設定へ適用します
    *
    * スレ設定を変えないコマンドは無視する
    * 同じ設定名が複数あれば後の値を使う
    * !バルサン は現在の最低 Lv が3以上なら変えない
    *
    * @param commands コマンド
    * @param settings 現在のスレ設定
    * @param boardLevel スレ設定に有効な最低 Lv が無い場合の現在値
    * @return 適用後のスレ設定
    */
  def applyTo(commands: List[ThreadCommand], settings: BbsSettings, boardLevel: Int): BbsSettings =
    commands.foldLeft(settings) {
      case (current, Setting(name, value)) => current.updated(name, value)
      case (current, IdChange)             => current.updated(IdChangeSetting, "checked")
      case (current, Stop | Add(_))        => current
      case (current, Balsan)               =>
        val now = current.get(Phoebe).flatMap(level).getOrElse(boardLevel)
        if (now >= BalsanLevel) current else current.updated(Phoebe, BalsanLevel.toString)
    }

  private def isCommand(line: String): Boolean =
    line.startsWith(SettingPrefix) || BalsanLine.matches(line) || IdChangeLine.matches(line) || StopLine.matches(line)

  private def read(line: String): Option[ThreadCommand] = line match {
    case SettingLine(name, value) => normalize(name, value.trim).map(Setting(name, _))
    case BalsanLine()             => Some(Balsan)
    case IdChangeLine()           => Some(IdChange)
    case StopLine()               => Some(Stop)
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
