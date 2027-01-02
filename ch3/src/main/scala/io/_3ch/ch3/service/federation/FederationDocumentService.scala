package io._3ch.ch3.service.federation

import cats.data.{Kleisli, OptionT}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Actor, ActorKey, ActorType, Board, FederatedObject, Post}
import io._3ch.ch3.model.federation.{ActorProfile, FederatedArticle}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 外部サーバに公開するActorと投稿の取得サービス
  */
object FederationDocumentService {

  /** outboxに載せる最近の投稿の件数 */
  private val OutboxLength = 10

  /**
    * 依存関係
    *
    * @param articles 投稿の変換の依存関係
    * @param findLocal ユーザー名からのActorの取得
    * @param findActiveKey Actorの有効な署名鍵の取得
    * @param findBoard 板の取得
    * @param findIcon アカウントのアイコンのパスの取得（内部アカウントID）
    * @param findObject Object IDに対応するレスの取得
    * @param listThreads 板のスレッドの取得（板ID、件数）
    * @param listByActor Actorの投稿の取得（Actor URI、件数）
    * @param countThreads 板のスレッドの数の取得
    * @param countObjects Actorの投稿の数の取得
    * @param countFollowers 承認済みのフォロワーの数の取得
    * @param countFollowing 承認済みのフォローの数の取得
    * @param findPost レスの取得
    */
  final case class Dependencies(
      articles: FederationArticleService.Dependencies,
      findLocal: String => Future[Option[Actor]],
      findActiveKey: String => Future[Option[ActorKey]],
      findBoard: BoardId => Future[Option[Board]],
      findIcon: String => Future[Option[String]],
      findObject: String => Future[Option[FederatedObject]],
      listThreads: (BoardId, Int) => Future[Vector[FederatedObject]],
      listByActor: (String, Int) => Future[Vector[FederatedObject]],
      countThreads: BoardId => Future[Int],
      countObjects: String => Future[Int],
      countFollowers: String => Future[Int],
      countFollowing: String => Future[Int],
      findPost: (BoardId, ThreadKey, Int) => Future[Option[Post]]
  )

  /**
    * 公開する投稿
    */
  enum Document {

    /**
      * 投稿
      *
      * @param article 投稿
      */
    case Published(article: FederatedArticle)

    /** 削除済みの投稿 */
    case Deleted
  }

  /**
    * outboxの内容
    *
    * @param total 投稿の総数
    * @param articles 新しい順の最近の投稿
    */
  final case class Outbox(total: Int, articles: Vector[FederatedArticle])

  /**
    * ActorのコレクションのURLの種類
    */
  enum Relation {

    /** フォロワー */
    case Followers

    /** フォロー */
    case Following
  }

  /**
    * Actorの公開情報を取得します
    *
    * @param deps 依存関係
    * @return ユーザー名からActorの公開情報へのKleisli射
    */
  def findProfile(deps: Dependencies): Kleisli[Future, String, Option[ActorProfile]] = Kleisli { username =>
    (for {
      actor <- OptionT(deps.findLocal(username))
      key <- OptionT(deps.findActiveKey(actor.id))
      board <- OptionT.liftF(actor.boardId.fold(Future.successful(Option.empty[Board]))(deps.findBoard))
      icon <- OptionT.liftF(actor.accountsId.fold(Future.successful(Option.empty[String]))(deps.findIcon))
    } yield ActorProfile.of(actor, key, board, icon, deps.articles.site)).value
  }

  /**
    * 投稿を取得します
    *
    * @param deps 依存関係
    * @return Object IDから投稿へのKleisli射
    */
  def findArticle(deps: Dependencies): Kleisli[Future, String, Option[Document]] = Kleisli { id =>
    deps.findObject(id).flatMap {
      case None                                      => Future.successful(None)
      case Some(stored) if stored.deletedAt.nonEmpty => Future.successful(Some(Document.Deleted))
      case Some(stored)                              =>
        assemble(deps, stored).map(_.fold[Option[Document]](Some(Document.Deleted))(article => Some(Document.Published(article))))
    }
  }

  /**
    * outboxの内容を取得します
    *
    * 板のGroup Actorではこのサイトの投稿で始まったスレッドを載せる
    *
    * @param deps 依存関係
    * @return ユーザー名からoutboxへのKleisli射
    */
  def findOutbox(deps: Dependencies): Kleisli[Future, String, Option[Outbox]] = Kleisli { username =>
    (for {
      actor <- OptionT(deps.findLocal(username))
      board = actor.boardId.filter(_ => actor.`type` == ActorType.BoardGroup)
      total <- OptionT.liftF(board.fold(deps.countObjects(actor.id))(deps.countThreads))
      stored <- OptionT.liftF(board.fold(deps.listByActor(actor.id, OutboxLength))(deps.listThreads(_, OutboxLength)))
      articles <- OptionT.liftF(Future.sequence(stored.map(assemble(deps, _))))
    } yield Outbox(total, articles.flatten)).value
  }

  /**
    * フォロワーかフォローの数を取得します
    *
    * 相手のActorは公開しない
    *
    * @param deps 依存関係
    * @return ユーザー名と種類から数へのKleisli射
    */
  def countRelations(deps: Dependencies): Kleisli[Future, (String, Relation), Option[Int]] = Kleisli { (username, relation) =>
    deps.findLocal(username).flatMap(_.fold(Future.successful(Option.empty[Int])) { actor =>
      (relation match {
        case Relation.Followers => deps.countFollowers(actor.id)
        case Relation.Following => deps.countFollowing(actor.id)
      }).map(Some(_))
    })
  }

  /** このサイトのActorの投稿だけを組み立てる */
  private def assemble(deps: Dependencies, stored: FederatedObject): Future[Option[FederatedArticle]] = (for {
    author <- OptionT(deps.articles.findActor(stored.actorsId)).filter(_.`type` != ActorType.External)
    number <- OptionT.fromOption[Future](stored.resNo)
    post <- OptionT(deps.findPost(stored.boardId, stored.threadKey, number)).filterNot(_.isAboned)
    addressed <- OptionT(FederationArticleService.assemble(deps.articles).run(FederationArticleService.Input(stored, post, author)))
  } yield addressed.article).value
}
