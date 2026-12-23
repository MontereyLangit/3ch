package io._3ch.common.domain.posting

/**
 * 投稿の数値文字参照の規則
 *
 * 参照（&#10; や &#x2605;）の正しい形と、使えない番号の定義
 * 背景は docs/design/issue-108-numeric-char-refs.md
 */
object CharReferences {

  /**
   * 正しい形の参照のうち、& の後に続く部分の正規表現
   *
   * JVM と JS で同じ意味になる書き方に限定
   */
  val Syntax: String = "#(?:[0-9]+|[xX][0-9a-fA-F]+);"

  /** 正しい形の参照全体に一致する正規表現 */
  private val Reference = ("&" + Syntax).r

  /** 名前欄で使えない、キャップの ★ とトリップの ◆ の番号 */
  private val NameMarks = Set(0x2605, 0x25c6)

  /**
   * 使えない数値文字参照が含まれるかを判定します
   *
   * 対象は制御文字、行区切り（U+2028・U+2029）、サロゲート、U+10FFFF 超を指す参照
   * 改行（LF・CR）は整形で <br> にするため対象外
   * 正しい形でない参照も対象外
   *
   * @param text 復号済みで整形前の文字列
   * @return 1 つでも含まれれば true
   */
  def hasForbidden(text: String): Boolean = exists(text)(_.forall(forbidden))

  /**
   * キャップの ★ かトリップの ◆ を指す数値文字参照が含まれるかを判定します
   *
   * 名前欄の検査に使用
   *
   * @param text 復号済みで整形前の文字列
   * @return 1 つでも含まれれば true
   */
  def hasNameMark(text: String): Boolean = exists(text)(_.exists(NameMarks.contains))

  private def exists(text: String)(rule: Option[Int] => Boolean): Boolean =
    Reference.findAllIn(text).exists(reference => rule(codePoint(reference)))

  /**
   * 参照が指す番号を取得します
   *
   * 先頭の 0 を除いて 8 桁以上なら、必ず U+10FFFF を超えるため None
   *
   * @param reference 正しい形の参照
   * @return 参照が指す番号
   */
  private def codePoint(reference: String): Option[Int] = {
    val body = reference.substring(2, reference.length - 1)
    val hex = body.startsWith("x") || body.startsWith("X")
    val digits = (if (hex) body.drop(1) else body).dropWhile(_ == '0')
    if (digits.isEmpty) Some(0)
    else Option.when(digits.length <= 7)(Integer.parseInt(digits, if (hex) 16 else 10))
  }

  private def forbidden(code: Int): Boolean =
    (code <= 0x1f && code != 0xa && code != 0xd) ||
      (code >= 0x7f && code <= 0x9f) || code == 0x2028 || code == 0x2029 ||
      (code >= 0xd800 && code <= 0xdfff) || code > 0x10ffff
}
