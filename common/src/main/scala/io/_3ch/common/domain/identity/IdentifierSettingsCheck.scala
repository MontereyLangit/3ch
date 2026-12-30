package io._3ch.common.domain.identity

import io._3ch.common.domain.BbsSettings

/** 識別子の設定値の誤り */
enum IdentifierSettingError {
  case UnknownSlip(value: String)
  case UnreleasedSlip(value: String)
  case RetiredSlip(value: String)
  case InvalidId(value: String)
  case InvalidReset(value: String)
  case InvalidNicknames(reason: NicknamePoolError)
}

/**
  * 識別子の設定の検証
  */
object IdentifierSettingsCheck {

  /**
    * 管理画面で保存する板設定の識別子の項目を検証します
    *
    * 書き換えたキーだけを調べ、空の値は通す
    * BBS_ID_RESET は BBS_SLIP を指定した板だけで調べ、BBS_SLIP を初めて指定するときは書き換えていなくても調べる
    *
    * @param previous 保存済みの板設定
    * @param next 保存する板設定
    * @param jisX0208 コードポイントが JIS X 0208 の文字かの判定
    * @return 成功 -> () | 失敗 -> 最初に見つけた誤り
    */
  def checkBoard(previous: BbsSettings, next: BbsSettings, jisX0208: Int => Boolean): Either[IdentifierSettingError, Unit] = {
    val before = values(previous)
    val after = values(next)
    def written(name: String): Option[String] = after.get(name).filter(value => value.nonEmpty && !before.get(name).contains(value))
    def usesSlip(settings: Map[String, String]): Boolean = settings.get("BBS_SLIP").flatMap(SlipMode.parse).isDefined
    val reset = if (!usesSlip(after)) {
      None
    } else if (!usesSlip(before)) {
      after.get("BBS_ID_RESET").filter(_.nonEmpty)
    } else {
      written("BBS_ID_RESET")
    }
    for {
      _ <- written("BBS_SLIP").flatMap(slipError).toLeft(())
      _ <- written("BBS_ID").filterNot(value => value == "on" || value == "off").map(IdentifierSettingError.InvalidId(_)).toLeft(())
      _ <- reset.filterNot(inRange).map(IdentifierSettingError.InvalidReset(_)).toLeft(())
      _ <- written("BBS_ASN_NICKNAMES").map(AsnNicknamePool.parse(_, jisX0208)) match {
        case Some(Left(reason)) => Left(IdentifierSettingError.InvalidNicknames(reason))
        case _                  => Right(())
      }
    } yield ()
  }

  /** キーと値の前後の空白を除いた設定 */
  private[identity] def values(settings: BbsSettings): Map[String, String] = {
    settings.value.foldLeft(Map.empty[String, String]) { case (acc, (name, value)) => acc.updated(name.trim, value.trim) }
  }

  private def slipError(value: String): Option[IdentifierSettingError] = {
    if (SlipMode.parse(value).isDefined) {
      None
    } else if (SlipMode.Unreleased.contains(value)) {
      Some(IdentifierSettingError.UnreleasedSlip(value))
    } else if (SlipMode.Retired.contains(value)) {
      Some(IdentifierSettingError.RetiredSlip(value))
    } else {
      Some(IdentifierSettingError.UnknownSlip(value))
    }
  }

  private def inRange(value: String): Boolean = {
    value.toLongOption.exists(n => n >= IdentifierPolicy.MinResetSeconds && n <= IdentifierPolicy.MaxResetSeconds)
  }
}
