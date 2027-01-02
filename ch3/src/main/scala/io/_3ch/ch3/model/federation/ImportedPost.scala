package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.Actor
import io._3ch.ch3.model.posting.{FormSanitizer, NusiMark, PosterName}
import io._3ch.ch3.common.model.posting.{CharReferences, NameField}

/**
  * 外部の投稿を、フォームで受け付けた投稿と同じ形に整えた内容
  *
  * @param name 名前
  * @param subject スレッドタイトル（返信なら空文字列）
  * @param message 本文
  * @param id 日付の後に出すID
  * @param nameSuffix 名前の後に付ける識別子とスレ主の印（無ければ空文字列）
  */
final case class ImportedPost(name: String, subject: String, message: String, id: String, nameSuffix: String)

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
    * @param isOwnerHost スレ主と同じサーバの投稿か（スレ立てなら真）
    */
  final case class Layout(board: String, nameLength: Int, subjectLength: Int, parent: Option[Int], starred: Boolean, isOwnerHost: Boolean)

  /**
    * 外部の投稿を変換します
    *
    * 題名の無いスレ立ては、本文の最初の行を題名にする
    * 他の掲示板が本文の先頭に書いた題名は除く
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
      val heading = post.title.map(FederatedText.ThreadLabel + _.trim)
      val untitled = heading.filter(cleaned.linesIterator.nextOption().contains).fold(cleaned)(cleaned.stripPrefix(_).trim)
      val anonymous = author.preferredUsername.exists(_.startsWith(LocalActorName.AnonymousPrefix))
      val (body, signature) = if (anonymous) FederatedText.splitSignature(untitled) else (untitled, None)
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
        id = FormSanitizer.sanitize(s"ID:${signature.flatMap(_.id).getOrElse(handle)}@$host"),
        nameSuffix = signature.fold("")(nameSuffix(_, layout))
      )
    }

  /** 識別子とスレ主の印。このサイトの規制で使う16桁の識別子の形をしたものは付けない */
  private def nameSuffix(signature: PosterSignature, layout: Layout): String = {
    val shown = NameField.withIdentity("", signature.slip.fold("")(slip => FormSanitizer.sanitize(plain(slip))))
    val slip = if (PosterName.comparable(shown).isEmpty) shown else ""
    slip + (if (signature.isOwner && layout.isOwnerHost) NusiMark.suffix else "")
  }

  /** ★と◆はこのサイトのキャップやトリップと区別できるように置き換える */
  private def plain(raw: String): String = {
    val text = if (CharReferences.hasForbidden(raw) || CharReferences.hasNameMark(raw)) raw.replace("&", "＆") else raw
    text.replace("★", "☆").replace("◆", "◇").replaceAll("\\s+", " ")
  }

  private def displayName(author: Actor, layout: Layout): String = {
    val raw = author.name.map(_.trim).filter(_.nonEmpty).orElse(author.preferredUsername).getOrElse("")
    val mark = if (layout.starred) " ★" else ""
    fit(plain(raw), layout.nameLength - mark.length) + mark
  }

  private def fit(value: String, limit: Int): String = {
    val points = CodePoint.findAllIn(value.take(limit * 2)).toVector
    Iterator.iterate(points)(_.dropRight(1)).map(kept => FormSanitizer.sanitize(kept.mkString))
      .find(_.length <= limit).getOrElse("")
  }
}
