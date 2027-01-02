package io._3ch.ch3.service.federation

import cats.data.Kleisli
import io._3ch.ch3.model.entity.{Actor, ActorType, FederatedObject, Post}
import io._3ch.ch3.model.federation.{ActorMention, FederatedArticle, FederatedText, FederationSite, RemoteUrl}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * レスを配送する投稿に変換するサービス
  */
object FederationArticleService {

  /**
    * 依存関係
    *
    * @param site このサイト
    * @param findActor Actorの取得
    * @param findByBoard 板のActorの取得
    * @param findByPost レスに対応する投稿の取得（板ID、スレッドキー、レス番号）
    */
  final case class Dependencies(
      site: FederationSite,
      findActor: String => Future[Option[Actor]],
      findByBoard: (BoardId, ActorType) => Future[Option[Actor]],
      findByPost: (BoardId, ThreadKey, Int) => Future[Option[FederatedObject]]
  )

  /**
    * 変換するレス
    *
    * @param stored レスに対応する投稿
    * @param post レス
    * @param author 投稿者
    */
  final case class Input(stored: FederatedObject, post: Post, author: Actor)

  /**
    * 配送する投稿と宛先
    *
    * @param article 投稿
    * @param group このサイトの板のGroup Actor
    * @param community スレッドが属する外部のGroup（このサイトの板のスレッドならNone）
    * @param parentAuthor 返信先の外部の投稿者
    */
  final case class Addressed(article: FederatedArticle, group: Actor, community: Option[Actor], parentAuthor: Option[Actor])

  /**
    * レスを配送する投稿に変換します
    *
    * 返信先は本文の最初のアンカーが指すレスにし、それが連合していなければ>>1にする
    *
    * @param deps 依存関係
    * @return 変換するレスから、投稿と宛先へのKleisli射（スレッドが連合していなければNone）
    */
  def assemble(deps: Dependencies): Kleisli[Future, Input, Option[Addressed]] = Kleisli { input =>
    val stored = input.stored
    val number = input.post.resNo
    def find(resNo: Int): Future[Option[FederatedObject]] =
      deps.findByPost(stored.boardId, stored.threadKey, resNo).map(_.filter(_.deletedAt.isEmpty))
    def actor(id: Option[String]): Future[Option[Actor]] = id.fold(Future.successful(Option.empty[Actor]))(deps.findActor)
    val anchored = if (number > 1) FederatedText.firstAnchor(input.post.message).filter(n => n > 1 && n < number) else None
    for {
      head <- if (number > 1) find(1) else Future.successful(Some(stored))
      anchor <- anchored.fold(Future.successful(Option.empty[FederatedObject]))(find)
      parent = if (number > 1) anchor.orElse(head) else None
      parentAuthor <- actor(parent.map(_.actorsId)).map(_.filter(_.`type` == ActorType.External))
      group <- deps.findByBoard(stored.boardId, ActorType.BoardGroup)
      community <- actor(head.flatMap(_.community))
    } yield
      for {
        _ <- head
        board <- group
      } yield Addressed(article(deps.site, input, community.getOrElse(board), parent, parentAuthor), board, community, parentAuthor)
  }

  private def article(
      site: FederationSite,
      input: Input,
      community: Actor,
      parent: Option[FederatedObject],
      parentAuthor: Option[Actor]
  ): FederatedArticle = {
    val (stored, post, author) = (input.stored, input.post, input.author)
    val thread = site.thread(stored.boardId, stored.threadKey)
    val message = parent.flatMap(_.resNo).fold(post.message)(FederatedText.withoutAnchor(post.message, _))
    // 公開Actorの投稿は投稿者自体が分かるので、匿名Actorの投稿にだけ付ける
    val signature = if (author.`type` == ActorType.BoardAnonymous) FederatedText.signature(post.id, post.name) else ""
    val mention = for {
      actor <- parentAuthor
      username <- actor.preferredUsername
      host <- RemoteUrl.host(actor.id)
    } yield ActorMention(actor.id, s"@$username@$host")
    FederatedArticle(
      id = stored.id,
      url = if (post.resNo > 1) s"$thread${post.resNo}/" else thread,
      author = author.id,
      followers = author.followers.getOrElse(""),
      community = community.id,
      title = post.subject.map(title => FederatedText.fromHtml(title.withoutCreator.value)),
      html = FederatedText.toHtml(message, thread, signature),
      text = FederatedText.toMfm(message, thread, signature),
      inReplyTo = parent.map(_.id),
      mention = mention,
      publishedAt = post.createdAt
    )
  }
}
