package io._3ch.bbs.model.auth

/**
  * メールで送る確認コードの制限
  */
object OneTimeCode {

  /** 1分のミリ秒 */
  private val Minute = 60000L

  /** 確認コードの桁数 */
  val Digits = 8

  /** 確認コードの有効期間（ミリ秒） */
  val Lifetime: Long = 10 * Minute

  /** 1つの確認コードを試せる回数 */
  val MaxAttempts = 5

  /**
    * 同じアカウントか同じ宛先に送れる回数
    *
    * 期間（ミリ秒）と、その期間に許す回数の組
    */
  val SendLimits: Vector[(Long, Int)] = Vector(Minute -> 1, 60 * Minute -> 5, 24 * 60 * Minute -> 10)

  /**
    * 入力から確認コードの数字だけを取り出します
    *
    * 空白とハイフンは読み飛ばす
    *
    * @param raw 入力
    * @return 確認コード
    */
  def parse(raw: String): Option[String] = Some(raw.filterNot(c => c == ' ' || c == '-')).filter(_.matches(s"[0-9]{$Digits}"))
}
