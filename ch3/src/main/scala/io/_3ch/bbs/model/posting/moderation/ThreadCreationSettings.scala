package io._3ch.bbs.model.posting.moderation

import io._3ch.common.model.BbsSettings

/**
  * スレ立て規制の設定の検証
  *
  * 旧形式の 件数/秒 も受け付ける
  */
object ThreadCreationSettings {

  /**
    * 検証済みの設定
    *
    * @param limits 件数と秒数の上限
    * @param asOnly ネットワークグループをASNだけで作るASN
    */
  final case class Parsed(limits: ThreadCreationRateLimit.Settings, asOnly: Set[String])

  private def integer(value: String, name: String, maximum: Long): Either[ThreadCreationSettingError, Long] = {
    if (!value.matches("[0-9]+")) Left(ThreadCreationSettingError.NonNegativeIntegerRequired(name))
    else value.toLongOption.filter(_ <= maximum).toRight(ThreadCreationSettingError.AboveMaximum(name, maximum))
  }

  /**
    * BBS_THREAD_JUNBAN_AS_ONLYからASNを読み取ります
    *
    * カンマか空白で区切り、ASは付けても付けなくてもよい
    *
    * @param value 設定の値
    * @return ASN、または設定の誤り
    */
  def parseAsOnly(value: String): Either[ThreadCreationSettingError, Set[String]] = {
    value.trim.split("[,\\s]+", -1).filter(_.nonEmpty).foldLeft[Either[ThreadCreationSettingError, Set[String]]](Right(Set.empty)) {
      (acc, token) =>
        val digits = token.toUpperCase.stripPrefix("AS")
        for {
          result <- acc
          asn <- integer(digits, "BBS_THREAD_JUNBAN_AS_ONLY", 4294967295L)
          _ <- Either.cond(asn > 0, (), ThreadCreationSettingError.PositiveAsnRequired)
        } yield result + asn.toString
    }
  }

  /**
    * 規制を免除する投稿者の段階（BBS_THREAD_PASS）を返します
    *
    * 設定が無いか知らない値なら、既定のprivilegedにする
    *
    * @param settings 板設定
    * @return 規制を免除する投稿者の段階
    */
  def pass(settings: BbsSettings): BypassLevel =
    settings.value.foldLeft(Option.empty[String]) { case (acc, (k, v)) => if (k.trim == "BBS_THREAD_PASS") Some(v) else acc }
      .flatMap(BypassLevel.parse).getOrElse(BypassLevel.Default)

  /**
    * 板設定からスレ立て規制の設定を読み取ります
    *
    * 設定名の前後の空白は除き、重複した設定は後に書かれたものを優先する
    *
    * @param settings 板設定
    * @return 検証済みの設定、または設定の誤り
    */
  def fromSettings(settings: BbsSettings): Either[ThreadCreationSettingError, Parsed] =
    parse(settings.value.foldLeft(Map.empty[String, String]) { case (acc, (k, v)) => acc.updated(k.trim, v) })

  /**
    * 設定名と値の組を検証します
    *
    * 件数は0〜1000、秒は0〜315360000
    *
    * @param values 設定名と値の組
    * @return 検証済みの設定、または設定の誤り
    */
  def parse(values: Map[String, String]): Either[ThreadCreationSettingError, Parsed] = {
    def limit(name: String, default: Int): Either[ThreadCreationSettingError, (Int, Double)] = {
      val parts = values.get(name).filter(_.nonEmpty).getOrElse(default.toString).split("/", -1)
      if (parts.length > 2) Left(ThreadCreationSettingError.InvalidFormat(name))
      else for {
        count <- integer(parts(0), name, 1000)
        reset <-
          integer(values.get(name + "_RESET").filter(_.nonEmpty).getOrElse(parts.lift(1).getOrElse("3600")), name + "_RESET", 315360000L)
      } yield (count.toInt, reset.toDouble)
    }
    for {
      normal <- limit("BBS_THREAD_TATESUGI", 1)
      broad <- limit("BBS_THREAD_JUNBAN", 1)
      asOnly <- parseAsOnly(values.getOrElse("BBS_THREAD_JUNBAN_AS_ONLY", ""))
    } yield Parsed(ThreadCreationRateLimit.Settings(normal._1, normal._2, broad._1, broad._2), asOnly)
  }
}
