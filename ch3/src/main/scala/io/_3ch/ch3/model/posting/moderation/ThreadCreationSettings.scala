package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.common.model.BbsSettings

/**
  * スレ立て規制の設定の検証
  *
  * 旧形式の 件数/秒 も受け付ける
  */
object ThreadCreationSettings {

  /**
    * 検証済みの設定
    *
    * @param tatesugi スレ立て履歴と照合する件数（0なら無効）
    * @param reset スレ立て履歴と照合する期間（秒）
    * @param interval 板全体のスレ立ての間隔（秒。0なら無効）
    * @param copipeInterval 同名のスレ立てを拒否する期間（秒。0なら無効）
    * @param asOnly 都道府県で分けずにASNだけで照合するASN
    */
  final case class Parsed(tatesugi: Int, reset: Int, interval: Int, copipeInterval: Int, asOnly: Set[Long])

  /** 秒数の上限 */
  private val MaxSeconds = 315360000L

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
  def parseAsOnly(value: String): Either[ThreadCreationSettingError, Set[Long]] = {
    value.trim.split("[,\\s]+", -1).filter(_.nonEmpty).foldLeft[Either[ThreadCreationSettingError, Set[Long]]](Right(Set.empty)) {
      (acc, token) =>
        val digits = token.toUpperCase.stripPrefix("AS")
        for {
          result <- acc
          asn <- integer(digits, "BBS_THREAD_JUNBAN_AS_ONLY", 4294967295L)
          _ <- Either.cond(asn > 0, (), ThreadCreationSettingError.PositiveAsnRequired)
        } yield result + asn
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
    val name = "BBS_THREAD_TATESUGI"
    val parts = values.get(name).filter(_.nonEmpty).getOrElse("1").split("/", -1)
    def seconds(key: String, default: String): Either[ThreadCreationSettingError, Int] =
      integer(values.get(key).filter(_.nonEmpty).getOrElse(default), key, MaxSeconds).map(_.toInt)
    for {
      _ <- Either.cond(parts.length <= 2, (), ThreadCreationSettingError.InvalidFormat(name))
      tatesugi <- integer(parts(0), name, 1000)
      reset <- seconds(name + "_RESET", parts.lift(1).getOrElse("3600"))
      interval <- seconds("BBS_THREAD_INTERVAL", "0")
      copipeInterval <- seconds("BBS_THREAD_COPIPE_INTERVAL", "86400")
      asOnly <- parseAsOnly(values.getOrElse("BBS_THREAD_JUNBAN_AS_ONLY", ""))
    } yield Parsed(tatesugi.toInt, reset, interval, copipeInterval, asOnly)
  }
}
