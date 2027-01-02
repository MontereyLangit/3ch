package io._3ch.ch3.common.model.auth

/**
  * 正規化したメールアドレス
  *
  * 送信先と、一意性の照合の両方に使う
  *
  * @param value 小文字のメールアドレス
  */
final case class EmailAddress private (value: String)

/**
  * メールアドレスの正規化
  */
object EmailAddress {

  /** 受け付ける最大の文字数 */
  private val MaxLength = 254

  /** ローカル部の最大の文字数 */
  private val MaxLocalLength = 64

  /** ローカル部の形式 */
  private val Local = "[a-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*"

  /** ドメインの1区切りの形式 */
  private val Label = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"

  /** ローカル部のドットと + 以降を区別しないドメイン */
  private val Gmail = Set("gmail.com", "googlemail.com")

  /**
    * 入力を正規化します
    *
    * 前後の空白を除いて小文字にする
    * Gmailは同じ受信箱に届くアドレスを1つにまとめる
    * 国際化ドメイン名はPunycodeで書かれたものだけを受け付ける
    *
    * @param raw 入力
    * @return メールアドレス
    */
  def parse(raw: String): Option[EmailAddress] = {
    val text = raw.trim.map(c => if (c >= 'A' && c <= 'Z') c.toLower else c)
    val at = text.lastIndexOf('@')
    Option.when(at > 0 && at <= MaxLocalLength && text.length <= MaxLength)((text.take(at), text.drop(at + 1)))
      .filter { case (local, domain) => local.matches(Local) && domain.matches(s"(?:$Label\\.)+$Label") }
      .map { case (local, domain) =>
        if (Gmail.contains(domain)) local.takeWhile(_ != '+').replace(".", "") -> "gmail.com" else local -> domain
      }
      .collect { case (local, domain) if local.nonEmpty => EmailAddress(s"$local@$domain") }
  }
}
