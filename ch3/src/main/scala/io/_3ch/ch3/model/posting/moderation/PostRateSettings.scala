package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.model.posting.moderation.PostRateLimit.{BoardSettings, ThreadSettings}
import io._3ch.ch3.common.model.BbsSettings

/**
  * 連投規制の段階（BBS_FR_LEVEL）
  *
  * Logは判定と記録だけして拒否しない
  */
enum PostRateLevel {
  case Off
  case Log

  /**
    * 拒否する段階
    *
    * flyRibbonがNoneなら広域連投規制を判定しない
    * 数値の大小は今は使わない
    *
    * @param flyRibbon 広域連投規制（FlyRibbon）の強さ
    */
  case Enforce(flyRibbon: Option[Int])

  /**
    * 広域連投規制を判定するかを返します
    *
    * Logは既定どおり判定して記録する
    *
    * @return 判定するかどうか
    */
  def checksFlyRibbon: Boolean = this match {
    case Off             => false
    case Log             => true
    case Enforce(number) => number.isDefined
  }
}

/**
  * 連投規制の段階の読み取り
  */
object PostRateLevel {

  /**
    * 設定が無いときの段階
    *
    * 規制し、広域連投規制も判定する
    */
  val Default: PostRateLevel = Enforce(Some(1))

  /**
    * 設定の値から段階を読み取ります
    *
    * 値が無ければDefault、空と0は広域連投規制だけを外す
    * 負数、大文字、知らない値などの不正な値はDefaultにする
    *
    * @param value BBS_FR_LEVELの値
    * @return 規制の段階
    */
  def parse(value: Option[String]): PostRateLevel = value.map(_.trim) match {
    case None                                 => Default
    case Some("off")                          => Off
    case Some("log")                          => Log
    case Some("")                             => Enforce(None)
    case Some(text) if text.matches("[0-9]+") => text.toIntOption.fold(Default)(number => Enforce(Option.when(number > 0)(number)))
    case Some(_)                              => Default
  }
}

/**
  * 連投規制の判定に使う値と設定
  *
  * @param level 規制の段階
  * @param pass 規制を免除する投稿者の段階（免除した投稿者の書き込みは履歴に数えない）
  * @param identity 投稿者の照合値
  * @param board 板単位の設定
  * @param thread スレ単位の設定
  * @param lv 投稿者のLv（未認証なら0）
  * @param copipe CoPiPeで照合する本文（判定しない板ではNone）
  */
final case class PostRateCheck(
    level: PostRateLevel,
    pass: BypassLevel,
    identity: PostRateIdentity,
    board: BoardSettings,
    thread: ThreadSettings,
    lv: Int = 0,
    copipe: Option[CopipeKey] = None
) {

  /**
    * 判定で拒否するかを返します
    *
    * 偽なら記録だけする
    *
    * @return 拒否するかどうか
    */
  def enforce: Boolean = level match {
    case PostRateLevel.Enforce(_)              => true
    case PostRateLevel.Off | PostRateLevel.Log => false
  }

  /**
    * 板単位の判定に使う設定を返します
    *
    * 広域連投規制を判定しない段階ではchecksFrを偽にする
    *
    * @return 板単位の設定
    */
  def boardSettings: BoardSettings = board.copy(checksFr = level.checksFlyRibbon)
}

/**
  * 連投規制の設定
  *
  * 不正な値は拒否せず既定値にする
  * BBS_FR_LEVELが不正な値なら、規制し広域連投規制も判定する段階にする
  *
  * @param level 規制の段階
  * @param pass 規制を免除する投稿者の段階
  * @param live BBS_LIVEが有効かどうか
  * @param board 板単位の設定
  * @param thread スレ単位の設定
  * @param copipeLevel CoPiPeの畳み込みレベル（判定しない板ではNone）
  */
final case class PostRateSettings(
    level: PostRateLevel,
    pass: BypassLevel,
    live: Boolean,
    board: BoardSettings,
    thread: ThreadSettings,
    copipeLevel: Option[Int]
) {

  /**
    * この投稿を判定するかを返します
    *
    * off、BBS_LIVE、回避レベルで免除される投稿者は判定も記録もしない
    *
    * @param poster 投稿者の情報
    * @return 判定するかどうか
    */
  def applies(poster: BypassPoster): Boolean =
    level != PostRateLevel.Off && !live && !pass.exempts(poster)
}

/**
  * 連投規制の設定の読み取り
  */
object PostRateSettings {

  /** BBS_FR_SECOND の既定（秒） */
  private val DefaultFrSeconds: Int = 1

  /** スレ立て時にスレ設定へ書き写さないキー */
  private val NotCopiedToThread: Set[String] =
    Set(
      "BBS_PHOEBE",
      "BBS_SMB48",
      "BBS_SAMBA24",
      "BBS_FR_SECOND",
      "BBS_THREAD_RENTOU",
      "BBS_THREAD_RENTOU_RESET",
      "BBS_RENTOU_PASS",
      "BBS_RENTOU_KEYS",
      "BBS_FR_LEVEL",
      "BBS_COPIPE",
      "BBS_THREAD_PASS"
    )

  /**
    * 板設定とスレ設定から連投規制の設定を読み取ります
    *
    * 板単位の件数と秒数はboardだけから、それ以外はmergedから読む
    *
    * @param board 板設定
    * @param merged 板設定（返信ならスレ設定を重ねたもの）
    * @return 連投規制の設定
    */
  def from(board: BbsSettings, merged: BbsSettings): PostRateSettings = {
    val boardValues = trimmed(board)
    val values = trimmed(merged)
    def integer(source: Map[String, String], name: String, default: Int, maximum: Int): Int =
      source.get(name).map(_.trim).filter(_.matches("[0-9]+")).flatMap(_.toIntOption).filter(_ <= maximum).getOrElse(default)
    val keys = PostRateKey.parse(values.getOrElse("BBS_RENTOU_KEYS", ""))
    PostRateSettings(
      level = PostRateLevel.parse(values.get("BBS_FR_LEVEL")),
      pass = BypassLevel.parse(values.getOrElse("BBS_RENTOU_PASS", "")).getOrElse(BypassLevel.Default),
      live = values.get("BBS_LIVE").exists(value => value == "checked" || value == "1"),
      board = BoardSettings(
        amount = Smb48Settings(
          timecount = integer(boardValues, "timecount", 200, 1000),
          timeclose = integer(boardValues, "timeclose", 40, 1000),
          limitSeconds = integer(boardValues, "timecount_limit", 86400, 315360000)
        ),
        smb48 = integer(boardValues, "BBS_SMB48", 0, 86400),
        samba24 = integer(boardValues, "BBS_SAMBA24", 10, 86400),
        fr = integer(boardValues, "BBS_FR_SECOND", DefaultFrSeconds, 86400),
        keys = keys
      ),
      thread = ThreadSettings(
        count = integer(values, "BBS_THREAD_RENTOU", 40, 1000),
        resetSeconds = integer(values, "BBS_THREAD_RENTOU_RESET", 3600, 315360000).toDouble,
        // スレの投稿者情報には識別子が無いので、IPと内部アカウントIDで照合する
        keys = Some(keys - PostRateKey.Shiki).filter(_.nonEmpty).getOrElse(PostRateKey.samba24)
      ),
      copipeLevel = Copipe.level(boardValues.get("BBS_COPIPE"))
    )
  }

  /**
    * スレ立て時にスレ設定へ書き写す板設定を返します
    *
    * NotCopiedToThreadのキーを除く
    *
    * @param settings 板設定
    * @return 書き写す設定
    */
  def copiedToThread(settings: BbsSettings): BbsSettings =
    BbsSettings(settings.value.filterNot { case (name, _) => NotCopiedToThread.contains(name.trim) })

  private def trimmed(settings: BbsSettings): Map[String, String] =
    settings.value.foldLeft(Map.empty[String, String]) { case (acc, (name, value)) => acc.updated(name.trim, value.trim) }
}
