package io._3ch.common.domain.posting

/** 投稿の数値文字参照（&#10; や &#x2605;）の形と、使えない番号の規則（docs/design/issue-108-numeric-char-refs.md） */
object CharReferences {

  /** & の後に続く、正しい形の参照。正規表現の一部で、JVM と JS で同じ意味になる書き方だけを使う */
  val Syntax: String = "#(?:[0-9]+|[xX][0-9a-fA-F]+);"

  private val Reference = ("&" + Syntax).r

  /** キャップの ★ とトリップの ◆ */
  private val NameMarks = Set(0x2605, 0x25c6)

  /** 制御文字・行区切り・文字でない番号を指す参照があるか。改行（LF・CR）は整形で <br> にするので含めない。正しい形でない参照は数えない */
  def hasForbidden(text: String): Boolean = exists(text)(_.forall(forbidden))

  /** キャップの ★ かトリップの ◆ を指す参照があるか。名前欄に使う */
  def hasNameMark(text: String): Boolean = exists(text)(_.exists(NameMarks.contains))

  private def exists(text: String)(rule: Option[Int] => Boolean): Boolean =
    Reference.findAllIn(text).exists(reference => rule(codePoint(reference)))

  /** 参照が指す番号。先頭の 0 を除いて 8 桁以上なら、必ず 0x10FFFF を超えるので None */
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
