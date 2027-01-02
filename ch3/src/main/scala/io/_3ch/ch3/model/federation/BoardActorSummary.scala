package io._3ch.ch3.model.federation

import io._3ch.ch3.model.entity.{ActorType, Board}
import io._3ch.ch3.model.posting.FormSanitizer

/**
  * 板のActorの自己紹介
  */
object BoardActorSummary {

  /**
    * 自己紹介のHTMLを作ります
    *
    * @param board 板
    * @param kind Actorの種類（匿名Actorなら名無しの説明、それ以外は板の説明にする）
    * @param site このサイト
    * @return HTML
    */
  def create(board: Board, kind: ActorType, site: FederationSite): String = {
    val title = if (board.title.endsWith("板")) board.title else s"${board.title}板"
    val name = s"2ch型掲示板『３ちゃんねる』（${site.host}）の$title"
    val paragraphs =
      if (kind == ActorType.BoardAnonymous) List(ofAnonymous(name, title, s"@${LocalActorName.group(board.boardId)}@${site.host}"))
      else ofBoard(name) :: ofRules(board.headTxt).toList
    paragraphs.map(text => s"<p>${FormSanitizer.sanitize(text)}</p>").mkString
  }

  private def ofBoard(name: String): String =
    s"""$name
       |フォローすると新しいスレッドが届きます。
       |スレッドに返信すると、掲示板に書き込めます。
       |返信内容は３ちゃんねるにも配送されます。""".stripMargin

  /** head.txtはタグを除き、改行とリンク先だけを残す */
  private def ofRules(headTxt: String): Option[String] =
    Option(FederatedText.fromHtml(headTxt)).filter(_.nonEmpty).map("板概要・ローカルルール：\n" + _)

  private def ofAnonymous(name: String, title: String, group: String): String =
    s"""$name（$group）の名無し
       |${title}の名無し投稿はすべてこのアカウントに紐づきます。
       |特定のユーザーのみ非表示にしたい場合は、お手数ですが、各投稿末尾に記載されているIDやID末尾等をミュートワードに設定してください。
       |この板の名無し投稿自体をミュートまたはブロックしたい場合は、このアカウント自体をミュート・ブロックしてください。""".stripMargin
}
