package io._3ch.common.model.posting

/**
  * datの各欄に埋め込まれたHTMLを、画面にそのまま差し込める形に整える
  *
  * 過去ログの装飾、リンク、画像のタグは残す
  * スクリプトなどの他のタグは文字として表示し、属性は下記のものだけを残す
  */
object DatHtml {

  /** 残す装飾のタグ（属性は除く） */
  private val Plain = Set(
    "b",
    "i",
    "u",
    "s",
    "strike",
    "del",
    "em",
    "strong",
    "big",
    "small",
    "sub",
    "sup",
    "tt",
    "center",
    "blockquote",
    "pre",
    "ruby",
    "rt",
    "rp"
  )

  /** 終了タグが無いタグ */
  private val Void = Set("br", "hr", "img")

  private val Tag = """ ?<(/?)([a-zA-Z]+)(\s[^<>]*|/)?> ?""".r
  private val Reference = """(?:&gt;|>){2}([1-9][0-9]{0,8})""".r
  private val BareAmpersand = """&(?!(?:[a-zA-Z][a-zA-Z0-9]*|#[0-9]+|#[xX][0-9a-fA-F]+);)"""

  /**
    * 変換の途中の状態
    *
    * @param html 変換済みのHTML
    * @param open 閉じていないタグ（内側から順）
    * @param at 次に読む位置
    */
  private final case class State(html: Vector[String], open: List[String], at: Int)

  /**
    * datの欄を、差し込めるHTMLにします
    *
    * &gt;&gt;n はレスへのリンクにする
    * 閉じていないタグは末尾で閉じ、対応する開始タグが無い終了タグは除く
    *
    * @param value datの欄
    * @param url スレッドのURL（末尾は /）
    * @return HTML
    */
  def render(value: String, url: String): String = {
    val done = Tag.findAllMatchIn(value).foldLeft(State(Vector.empty, Nil, 0)) { (state, found) =>
      val name = found.group(2).toLowerCase
      val source = found.matched
      val read = state.copy(html = state.html :+ text(value.substring(state.at, found.start), url, state.open), at = found.end)
      // 改行のタグの前後の空白はdatの書式なので除き、それ以外は残す
      val (before, after) =
        if (name == "br") ("", "") else (if (source.startsWith(" ")) " " else "", if (source.endsWith(" ")) " " else "")
      val (html, open) =
        if (found.group(1).nonEmpty && name != "br") close(name, source.trim, state.open)
        else start(name, Option(found.group(3)).getOrElse(""), source.trim, state.open)
      read.copy(html = read.html :+ s"$before$html$after", open = open)
    }
    (done.html :+ text(value.substring(done.at), url, done.open)).mkString + done.open.map(name => s"</$name>").mkString
  }

  private def start(name: String, attributes: String, source: String, open: List[String]): (String, List[String]) = {
    def attribute(key: String, accepted: String): Option[String] =
      s"""(?i)(?:^|\\s)$key\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s"']+))""".r.findFirstMatchIn(attributes)
        .flatMap(found => (1 to 3).flatMap(index => Option(found.group(index))).headOption.map(_.trim))
        .filter(_.matches(accepted)).map(value => escape(value))
    val address = "(?i)(?:https?://|/(?![/\\\\])).*"
    name match {
      case "br" | "hr"               => (s"<$name>", open)
      case _ if Plain.contains(name) => (s"<$name>", name :: open)
      case "font"                    =>
        val color = attribute("color", "#?[0-9a-zA-Z]+").fold("")(value => s""" color="$value"""")
        val size = attribute("size", "[+-]?[1-7]").fold("")(value => s""" size="$value"""")
        (s"<font$color$size>", "font" :: open)
      // 相対パスやスクリプトのリンクは文字だけを残し、>>n なら改めてリンクにする
      case "a" if open.contains("a") => ("", open)
      case "a"                       =>
        attribute("href", address).fold(("", open))(href => (s"""<a href="$href" rel="nofollow noopener noreferrer">""", "a" :: open))
      case "img" => (attribute("src", address).fold(escape(source))(src => s"""<img src="$src" alt="" loading="lazy">"""), open)
      case _     => (escape(source), open)
    }
  }

  private def close(name: String, source: String, open: List[String]): (String, List[String]) = {
    val (inner, outer) = open.span(_ != name)
    outer match {
      case _ :: rest => (inner.map(tag => s"</$tag>").mkString + s"</$name>", rest)
      case Nil       =>
        val known = Plain.contains(name) || Void.contains(name) || name == "font" || name == "a"
        (if (known) "" else escape(source), open)
    }
  }

  private def text(value: String, url: String, open: List[String]): String = {
    val pieces = if (open.contains("a")) Vector.empty else Reference.findAllMatchIn(value).toVector
    val (html, at) = pieces.foldLeft((Vector.empty[String], 0)) { case ((acc, from), found) =>
      val link = s"""<a href="${escape(url)}#${found.group(1)}" class="text-blue-700 underline">&gt;&gt;${found.group(1)}</a>"""
      (acc :+ escape(value.substring(from, found.start)) :+ link, found.end)
    }
    (html :+ escape(value.substring(at))).mkString
  }

  /** 文字参照は残し、それ以外のHTMLの特殊文字をエスケープする */
  private def escape(value: String): String =
    value.replaceAll(BareAmpersand, "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
