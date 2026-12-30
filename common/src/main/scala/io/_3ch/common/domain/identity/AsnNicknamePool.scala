package io._3ch.common.domain.identity

/** ニックネームの一覧の設定値が不正な理由 */
enum NicknamePoolError {
  case TooMany(count: Int)
  case TooLong(entry: String)
  case UnsafeCharacter(entry: String)
}

/**
  * 検証済みの AS ニックネームの一覧
  *
  * 重複の無い 1〜256 件
  *
  * @param entries ニックネーム
  */
final case class AsnNicknamePool private (entries: Vector[String]) {

  /**
    * ハッシュから求めた数でニックネームを選びます
    *
    * @param index 0 以上の数
    * @return ニックネーム
    */
  def pick(index: Long): String = entries((index % entries.size).toInt)
}

object AsnNicknamePool {

  /** 1 件の最大文字数（コードポイント数） */
  val MaxLength: Int = 16

  /** 最大件数 */
  val MaxEntries: Int = 256

  private val Marks: Set[Int] = "★☆◆◇".map(_.toInt).toSet

  /**
    * BBS_ASN_NICKNAMES の値を読みます
    *
    * 半角カンマで区切り、前後の空白と空の項目、重複を除く
    * 使える文字は ASCII の英数字と JIS X 0208（★☆◆◇ を除く）
    * 値が無いか空の項目だけなら一覧なし
    *
    * @param raw 設定値
    * @param jisX0208 コードポイントが JIS X 0208 の文字かの判定
    * @return 成功 -> 一覧 | 失敗 -> 不正な理由
    */
  def parse(raw: String, jisX0208: Int => Boolean): Either[NicknamePoolError, Option[AsnNicknamePool]] = {
    val entries = raw.split(",").iterator.map(_.trim).filter(_.nonEmpty).toVector.distinct
    if (entries.isEmpty) {
      Right(None)
    } else if (entries.sizeIs > MaxEntries) {
      Left(NicknamePoolError.TooMany(entries.size))
    } else {
      entries.iterator.flatMap(check(_, jisX0208)).nextOption().toLeft(Some(AsnNicknamePool(entries)))
    }
  }

  private def check(entry: String, jisX0208: Int => Boolean): Option[NicknamePoolError] = {
    if (entry.codePointCount(0, entry.length) > MaxLength) {
      Some(NicknamePoolError.TooLong(entry))
    } else if (!entry.forall(c => safe(c, jisX0208))) {
      Some(NicknamePoolError.UnsafeCharacter(entry))
    } else {
      None
    }
  }

  /** JIS X 0208 は基本多言語面だけなので、UTF-16 の 1 単位ずつ調べる */
  private def safe(c: Char, jisX0208: Int => Boolean): Boolean = {
    if (c < 128) {
      (c >= '0' && c <= '9') ||
      (c >= 'A' && c <= 'Z') ||
      (c >= 'a' && c <= 'z')
    } else {
      !Marks.contains(c.toInt) && jisX0208(c.toInt)
    }
  }
}
