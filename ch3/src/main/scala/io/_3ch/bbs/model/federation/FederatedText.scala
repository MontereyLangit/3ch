package io._3ch.bbs.model.federation

import io._3ch.common.model.posting.{DatHtml, SettingNote}

import scala.util.matching.Regex

/**
  * datの本文と、外部サーバの投稿の本文の変換
  */
object FederatedText {

  /** タグの前後で行を分ける要素 */
  private val Blocks = Set("p", "div", "blockquote", "pre", "ul", "ol", "li", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "table", "tr")

  /** 中身を読まない要素 */
  private val Hidden = "(?is)<(script|style|template)\\b[^>]*>.*?</\\1\\s*>"

  private val Token = """(?s)<!--.*?-->|<(/?)([a-zA-Z][a-zA-Z0-9]*)((?:[^<>"']|"[^"]*"|'[^']*')*)>""".r
  private val Href = """(?i)\bhref\s*=\s*(?:"([^"]*)"|'([^']*)')""".r
  private val Entity = """&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);""".r
  private val NamedEntities = Map("amp" -> "&", "lt" -> "<", "gt" -> ">", "quot" -> "\"", "apos" -> "'", "nbsp" -> " ")
  private val Url = """(^|[^"'=])(https?://(?:[^\s<>"'&\u3000-\u30ff]|&amp;)+)""".r
  private val Anchor = """(?:&gt;|>|＞){2}([1-9][0-9]{0,2})(?![0-9])""".r
  private val TailId = """(?s)(.*?)\s*ID:([A-Za-z0-9+/]{1,16})\s*""".r
  private val LeadingMentions = """^(?:\s*@[A-Za-z0-9_.-]+(?:@[A-Za-z0-9.:-]+)?)+\s*""".r

  /**
    * 変換の途中の状態
    *
    * @param text 変換済みの文字列
    * @param link 開いているリンクのURLと、その始まりの位置
    * @param at 次に読む位置
    */
  private final case class State(text: String, link: Option[(String, Int)], at: Int)

  /**
    * 外部の投稿のHTMLを、改行を含む文字列にします
    *
    * リンクは、表示がURLと違うときだけURLを後ろに足す
    *
    * @param html 本文のHTML
    * @return 文字列
    */
  def fromHtml(html: String): String = {
    val source = html.replaceAll(Hidden, "").replaceAll("[\r\n\t]+", " ")
    val done = Token.findAllMatchIn(source).foldLeft(State("", None, 0)) { (state, found) =>
      val read = state.copy(text = state.text + decode(source.substring(state.at, found.start)), at = found.end)
      val closing = Option(found.group(1)).exists(_.nonEmpty)
      Option(found.group(2)).map(_.toLowerCase) match {
        case Some("br")                          => read.copy(text = read.text + "\n")
        case Some("a") if closing                => closeLink(read)
        case Some("a")                           => read.copy(link = href(found).map(_ -> read.text.length))
        case Some("p") if closing                => read.copy(text = read.text + "\n\n")
        case Some(name) if Blocks.contains(name) =>
          read.copy(text = if (read.text.isEmpty || read.text.endsWith("\n")) read.text else read.text + "\n")
        case _ => read
      }
    }
    (done.text + decode(source.substring(done.at))).replaceAll(" *\n *", "\n").replaceAll("\n{3,}", "\n\n").trim
  }

  /**
    * datの本文を、配送するHTMLにします
    *
    * >>1に足した設定の変更内容は除く
    *
    * @param message datの本文
    * @param url スレッドのURL
    * @param id 末尾に付けるID（付けなければ空文字列）
    * @return HTML
    */
  def toHtml(message: String, url: String, id: String): String = {
    val linked = Url.replaceAllIn(
      SettingNote.split(message)._1,
      found => {
        val address = found.group(2)
        Regex.quoteReplacement(s"""${found.group(1)}<a href="$address">$address</a>""")
      }
    )
    s"<p>${DatHtml.render(linked, url)}</p>" + (if (id.isEmpty) "" else s"<p>$id</p>")
  }

  /**
    * datの本文を、配送する文字列にします
    *
    * @param message datの本文
    * @param id 末尾に付けるID（付けなければ空文字列）
    * @return 改行を含む文字列
    */
  def toPlain(message: String, id: String): String = {
    val body = fromHtml(SettingNote.split(message)._1)
    if (id.isEmpty) body else s"$body\n\n$id"
  }

  /**
    * 本文の最初のアンカーが指すレス番号を返します
    *
    * @param message datの本文
    * @return レス番号
    */
  def firstAnchor(message: String): Option[Int] = Anchor.findFirstMatchIn(message).flatMap(_.group(1).toIntOption)

  /**
    * 本文を、内容と末尾のIDに分けます
    *
    * @param text 本文の文字列
    * @return 内容と、ID:を除いたID（無ければ空文字列）
    */
  def splitId(text: String): (String, String) = text match {
    case TailId(body, id) => (body, id)
    case _                => (text, "")
  }

  /**
    * 本文の先頭に並んだメンションを除きます
    *
    * @param text 本文の文字列
    * @return 残りの本文
    */
  def withoutMentions(text: String): String = LeadingMentions.replaceFirstIn(text, "")

  /**
    * 本文から、板のGroup Actorへのメンションを除きます
    *
    * @param text 本文の文字列
    * @param username Group Actorのユーザー名
    * @return 残りの本文
    */
  def withoutMention(text: String, username: String): String =
    text.replaceAll(s"(?i)(^|[^A-Za-z0-9_])@${Regex.quote(username)}(?:@[A-Za-z0-9.:-]+)?(?![A-Za-z0-9_])[ ]?", "$1").trim

  private def closeLink(state: State): State = state.link.fold(state) { case (url, start) =>
    val shown = state.text.substring(start).trim
    val self = shown.startsWith("@") || shown.startsWith("#") || shown.startsWith("http") || url.endsWith(shown)
    state.copy(text = if (self || shown.isEmpty) state.text else s"${state.text} $url ", link = None)
  }

  private def href(found: Regex.Match): Option[String] = Href.findFirstMatchIn(found.group(3))
    .flatMap(value => Option(value.group(1)).orElse(Option(value.group(2)))).map(decode).filter(_.matches("https?://\\S+"))

  private def decode(text: String): String = Entity.replaceAllIn(
    text,
    found => {
      val name = found.group(1)
      val code =
        if (!name.startsWith("#")) None
        else if (name.startsWith("#x") || name.startsWith("#X")) Some(Integer.parseInt(name.drop(2), 16))
        else Some(name.drop(1).toInt)
      val decoded = code.fold(NamedEntities.getOrElse(name, found.matched)) { value =>
        if (Character.isValidCodePoint(value)) new String(Character.toChars(value)) else ""
      }
      Regex.quoteReplacement(decoded)
    }
  )
}
