package io._3ch.bbs.model.federation

import io._3ch.bbs.model.entity.Actor
import io._3ch.bbs.model.posting.FormSanitizer
import io._3ch.common.model.posting.CharReferences

/**
  * 外部の投稿を、フォームで受け付けた投稿と同じ形に整えた内容
  *
  * @param name 名前
  * @param subject スレッドタイトル（返信なら空文字列）
  * @param message 本文
  * @param id 日付の後に出すID
  */
final case class ImportedPost(name: String, subject: String, message: String, id: String)

/**
  * 外部の投稿の変換
  */
object ImportedPost {

  /** 本文として受け付ける最大の文字数 */
  private val MaxLength = 65536

  /** サロゲートペアを分けずに1文字ずつ読む */
  private val CodePoint = "(?s).".r

  /**
    * 変換に使う表示の設定
    *
    * @param board 投稿先の板のGroup Actorのユーザー名
    * @param nameLength 名前の最大の文字数
    * @param subjectLength スレッドタイトルの最大の文字数
    * @param parent 返信先のレス番号（スレ立てならNone）
    * @param starred ★を表示するActorか
    */
  final case class Layout(board: String, nameLength: Int, subjectLength: Int, parent: Option[Int], starred: Boolean)

  /**
    * 外部の投稿を変換します
    *
    * 題名の無いスレ立ては、本文の最初の行を題名にする
    * 名前と題名は、上限に収まるように末尾を切る
    *
    * @param post 投稿
    * @param author 投稿者
    * @param layout 表示の設定
    * @return 変換した内容（本文が無いか長すぎるか、使えない文字参照があればNone）
    */
  def convert(post: RemoteObject, author: Actor, layout: Layout): Option[ImportedPost] =
    Option.when(post.content.length <= MaxLength * 2)(()).flatMap { _ =>
      val plain = FederatedText.fromHtml(post.content)
      val mentioned = FederatedText.withoutMention(plain, layout.board)
      val cleaned = if (layout.parent.isDefined) FederatedText.withoutMentions(mentioned) else mentioned
      val anonymous = author.preferredUsername.exists(_.startsWith(LocalActorName.AnonymousPrefix))
      val (body, tail) = if (anonymous) FederatedText.splitId(cleaned) else (cleaned, "")
      val links = post.links.filterNot(body.contains(_))
      val anchor =
        layout.parent.filter(number => number > 1 && !FederatedText.firstAnchor(body).contains(number)).map(number => s">>$number")
      val text = (anchor.toList ++ List(body).filter(_.nonEmpty) ++ links).mkString("\n")
      val firstLine = body.linesIterator.map(_.trim).find(_.nonEmpty).orElse(links.headOption)
      val subject = if (layout.parent.isDefined) Some("") else post.title.filter(_.trim.nonEmpty).orElse(firstLine)
      val host = RemoteUrl.host(author.id).getOrElse("")
      val handle = author.preferredUsername.map(name => s"@$name").getOrElse("")
      for {
        title <- subject
        if text.nonEmpty && text.length <= MaxLength && !CharReferences.hasForbidden(text) && !CharReferences.hasForbidden(title)
      } yield ImportedPost(
        name = displayName(author, layout),
        subject = fit(title.replaceAll("\\s+", " ").trim, layout.subjectLength),
        message = FormSanitizer.sanitize(text),
        id = FormSanitizer.sanitize(if (tail.nonEmpty) s"ID:$tail@$host" else s"ID:$handle@$host")
      )
    }

  /** ★と◆は、このサイトのキャップやトリップと区別できるように置き換える */
  private def displayName(author: Actor, layout: Layout): String = {
    val raw = author.name.map(_.trim).filter(_.nonEmpty).orElse(author.preferredUsername).getOrElse("")
    val plain = if (CharReferences.hasForbidden(raw) || CharReferences.hasNameMark(raw)) raw.replace("&", "＆") else raw
    val mark = if (layout.starred) " ★" else ""
    fit(plain.replace("★", "☆").replace("◆", "◇").replaceAll("\\s+", " "), layout.nameLength - mark.length) + mark
  }

  private def fit(value: String, limit: Int): String = {
    val points = CodePoint.findAllIn(value.take(limit * 2)).toVector
    Iterator.iterate(points)(_.dropRight(1)).map(kept => FormSanitizer.sanitize(kept.mkString))
      .find(_.length <= limit).getOrElse("")
  }
}
