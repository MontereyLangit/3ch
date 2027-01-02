package io._3ch.ch3.model.federation

import io._3ch.ch3.model.posting.{NusiMark, PosterName}
import io._3ch.ch3.common.model.posting.{DatHtml, SettingNote}

import scala.util.matching.Regex

/**
  * datの本文と、外部サーバの投稿の本文の変換
  */
object FederatedText {

  /** 題名を読まないサーバに送る本文で、スレッドタイトルの前に付ける見出し */
  val ThreadLabel = "スレタイ: "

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
  private val AnyAnchor = """(?:&gt;|>|＞){2}[0-9]""".r
  private val TextAnchor = """>>([1-9][0-9]{0,8})""".r
  private val Signature =
    """(?s)(.*?)\s*\[(?=ID:|\()(?:ID: ?([A-Za-z0-9+/]{1,16}))?(?: ?\((?!主\))([^()\[\]\n]{1,64})\))?( ?\(主\))?\]\s*""".r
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
    * datの本文を配送するHTMLにします
    *
    * >>1に足した設定の変更内容は除く
    *
    * @param message datの本文
    * @param url スレッドのURL
    * @param signature 末尾に付ける投稿者の表示（付けなければ空文字列）
    * @return HTML
    */
  def toHtml(message: String, url: String, signature: String): String = {
    val linked = Url.replaceAllIn(
      SettingNote.split(message)._1,
      found => {
        val address = found.group(2)
        Regex.quoteReplacement(s"""${found.group(1)}<a href="$address">$address</a>""")
      }
    )
    s"<p>${DatHtml.render(linked, url)}${if (signature.isEmpty) "" else s"<br>$signature"}</p>"
  }

  /**
    * datの本文をMisskeyの書式（MFM）で配送する文字列にします
    *
    * 行頭の &gt;&gt; は引用になるので、アンカーはレスへのリンクにする
    *
    * @param message datの本文
    * @param url スレッドのURL
    * @param signature 末尾に付ける投稿者の表示（付けなければ空文字列）
    * @return 改行を含む文字列
    */
  def toMfm(message: String, url: String, signature: String): String = {
    val body = TextAnchor.replaceAllIn(
      fromHtml(SettingNote.split(message)._1),
      found => Regex.quoteReplacement(s"[>>${found.group(1)}]($url#${found.group(1)})")
    )
    if (signature.isEmpty) body else s"$body\n${fromHtml(signature)}"
  }

  /**
    * datの本文から、返信先を指すアンカーを除きます
    *
    * 返信先はinReplyToで伝わり、受信側が復元する
    * 本文の先頭に単独であるものだけを除き、他にもアンカーがあるか、文に続くときは残す
    * アンカーしか無い本文はそのまま返す
    *
    * @param message datの本文
    * @param number 返信先のレス番号
    * @return 残りの本文
    */
  def withoutAnchor(message: String, number: Int): String = {
    val rest = message.replaceFirst(s"^\\s*(?:&gt;|>|＞){2}$number(?:\\s*<br>\\s*|\\s+|$$)", "").trim
    if (AnyAnchor.findAllIn(message).length > 1 || fromHtml(rest).isEmpty) message else rest
  }

  /**
    * 本文の最初のアンカーが指すレス番号を返します
    *
    * @param message datの本文
    * @return レス番号
    */
  def firstAnchor(message: String): Option[Int] = Anchor.findFirstMatchIn(message).flatMap(_.group(1).toIntOption)

  /**
    * 匿名の投稿の末尾に付ける、投稿者の表示を作ります
    *
    * [ID:xxxxxxxxAR (識別子) (主)] の形で、無いものは省く
    *
    * @param id 日付の後のID
    * @param name 名前欄（識別子とスレ主の印を含む）
    * @return datの書式の文字列（どれも無ければ空文字列）
    */
  def signature(id: String, name: String): String = {
    val slip = PosterName.shikibetsu(name)
    val parts = List(
      Option.when(id.startsWith("ID:"))(id),
      Option.when(slip.nonEmpty)(s"($slip)"),
      Option.when(name.endsWith(NusiMark.suffix))("(主)")
    ).flatten
    if (parts.isEmpty) "" else parts.mkString("[", " ", "]")
  }

  /**
    * 本文を、内容と末尾の投稿者の表示に分けます
    *
    * @param text 本文の文字列
    * @return 内容と、投稿者の表示（無ければNone）
    */
  def splitSignature(text: String): (String, Option[PosterSignature]) = text match {
    case Signature(body, id, slip, owner) => (body, Some(PosterSignature(Option(id), Option(slip), Option(owner).isDefined)))
    case _                                => (text, None)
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
