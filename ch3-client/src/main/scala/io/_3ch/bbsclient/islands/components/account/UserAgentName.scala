package io._3ch.bbsclient.islands.components.account

/**
  * User-Agentの表示名
  */
private[bbsclient] object UserAgentName {

  /** 表示名の最大の文字数 */
  private val MaxLength = 60

  /**
    * ブラウザの目印
    *
    * ほかのブラウザの名前も含むものから順に調べる
    */
  private val Browsers = List(
    "Edg" -> "Edge",
    "OPR/" -> "Opera",
    "Firefox/" -> "Firefox",
    "FxiOS/" -> "Firefox",
    "CriOS/" -> "Chrome",
    "Chrome/" -> "Chrome",
    "Safari/" -> "Safari"
  )

  /**
    * OSの目印
    *
    * iPhoneのUser-AgentはMac OS Xも含むので先に調べる
    */
  private val Systems =
    List("iPhone" -> "iPhone", "iPad" -> "iPad", "Android" -> "Android", "Windows" -> "Windows", "Mac OS X" -> "Mac", "Linux" -> "Linux")

  /**
    * User-Agentに対応する端末の表示名を返します
    *
    * 専ブラは Monazilla/x.xx の後の名前を使う
    * 見分けられなければ先頭だけを返す
    *
    * @param userAgent User-Agent
    * @return 表示名
    */
  def of(userAgent: String): String = {
    val value = userAgent.trim
    if (value.isEmpty) "不明な端末"
    else if (value.startsWith("Monazilla/")) {
      val name = value.dropWhile(_ != ' ').trim.stripPrefix("(").stripSuffix(")").trim
      shorten(if (name.isEmpty) value else name)
    } else {
      val browser = Browsers.collectFirst { case (mark, name) if value.contains(mark) => name }
      val system = Systems.collectFirst { case (mark, name) if value.contains(mark) => name }
      browser.fold(shorten(value))(name => system.fold(name)(os => s"$name（$os）"))
    }
  }

  private def shorten(value: String): String = if (value.length <= MaxLength) value else s"${value.take(MaxLength)}…"
}
