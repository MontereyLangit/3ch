package io._3ch.ch3.service.federation

import cats.data.{Kleisli, OptionT}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Actor, ActorType, FederatedObject, Post}
import io._3ch.ch3.model.federation.{LocalPost, OutboundActivity}
import io._3ch.ch3.model.posting.moderation.ThreadModeration
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * このサイトの投稿の配送サービス
  */
object FederationPublishService {

  /**
    * 依存関係
    *
    * @param articles 投稿の変換の依存関係
    * @param findByAccount アカウントの公開Actorの取得
    * @param insertObject レスと投稿の対応の追加
    * @param updateDeleted 投稿を削除済みにする（Object ID、削除時刻）
    * @param updateThreadDeleted スレッドの投稿をすべて削除済みにする（板ID、スレッドキー、削除時刻）
    * @param updateThreadPlace スレッドの移動の反映（移動元、移動先）
    * @param findPost レスの取得
    * @param listInboxes フォロワーの配送先の取得
    * @param listReaderInboxes フォロワーがいるサーバごとの、フォロワー1人のinboxの取得
    * @param isBlocked ブロックしているか（ブロックする側、される側）
    * @param send Activityの配送の予約（Activity、inboxのURL）
    * @param newId 推測できないIDの生成
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      articles: FederationArticleService.Dependencies,
      findByAccount: String => Future[Option[Actor]],
      insertObject: FederatedObject => Future[Unit],
      updateDeleted: (String, Long) => Future[Boolean],
      updateThreadDeleted: (BoardId, ThreadKey, Long) => Future[Unit],
      updateThreadPlace: ((BoardId, ThreadKey), (BoardId, ThreadKey)) => Future[Unit],
      findPost: (BoardId, ThreadKey, Int) => Future[Option[Post]],
      listInboxes: String => Future[Vector[String]],
      listReaderInboxes: String => Future[Vector[String]],
      isBlocked: (String, String) => Future[Boolean],
      send: (OutboundActivity, Vector[String]) => Future[Unit],
      newId: () => String,
      nowMillis: () => Long
  )

  /**
    * スレッドへの操作
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param action 操作
    */
  final case class ModerationInput(board: BoardId, key: ThreadKey, action: ThreadModeration)

  /**
    * 投稿を配送します
    *
    * 投稿者のActorが無いか、>>1が連合していないスレッドへの返信なら何もしない
    *
    * @param deps 依存関係
    * @return 投稿から完了へのKleisli射
    */
  def publish(deps: Dependencies): Kleisli[Future, LocalPost, Unit] = Kleisli { local =>
    val site = deps.articles.site
    val found =
      if (local.authorType == ActorType.Public) deps.findByAccount(local.accountId)
      else deps.articles.findByBoard(local.boardId, local.authorType)
    (for {
      author <- OptionT(found)
      stored = FederatedObject(
        site.post(local.boardId, local.threadKey, local.post.resNo),
        author.id,
        local.boardId,
        local.threadKey,
        Some(local.post.resNo),
        None,
        local.post.createdAt,
        None
      )
      addressed <- OptionT(
        FederationArticleService.assemble(deps.articles).run(FederationArticleService.Input(stored, local.post, author))
      )
      _ <- OptionT.liftF(deps.insertObject(stored))
      _ <- OptionT.liftF(distribute(deps, author, addressed, OutboundActivity.Create(activityId(deps), addressed.article)))
      _ <- OptionT.liftF {
        // Createの中継を読めないサーバ（Mastodonなど）のフォロワーにも、新しいスレッドを届ける
        if (local.post.resNo > 1) Future.unit
        else deps.listInboxes(addressed.group.id)
          .flatMap(deps.send(OutboundActivity.Share(activityId(deps), addressed.group.id, stored.id), _))
      }
    } yield ()).value.map(_ => ())
  }

  /**
    * 管理画面での操作を、配送した投稿に反映します
    *
    * スレッドの削除では>>1の削除だけを配送し、残りのレスは取得されたときに削除済みと答える
    * 外部の投稿はこのサイトでの対応だけを変える
    *
    * @param deps 依存関係
    * @return 操作から完了へのKleisli射
    */
  def moderate(deps: Dependencies): Kleisli[Future, ModerationInput, Unit] = Kleisli { input =>
    def stored(number: Int): Future[Option[FederatedObject]] =
      deps.articles.findByPost(input.board, input.key, number).map(_.filter(_.deletedAt.isEmpty))
    input.action match {
      case ThreadModeration.DeletePost(number)        => stored(number).flatMap(_.fold(Future.unit)(withdraw(deps, _)))
      case ThreadModeration.EditPost(number, _, _, _) => stored(number).flatMap(_.fold(Future.unit)(revise(deps, _)))
      case ThreadModeration.Delete                    =>
        for {
          head <- stored(1)
          _ <- head.fold(Future.unit)(withdraw(deps, _))
          _ <- deps.updateThreadDeleted(input.board, input.key, deps.nowMillis())
        } yield ()
      case ThreadModeration.Move(board, key)               => deps.updateThreadPlace((input.board, input.key), (board, key))
      case ThreadModeration.Stop | ThreadModeration.Resume => Future.unit
    }
  }

  private def withdraw(deps: Dependencies, stored: FederatedObject): Future[Unit] = for {
    _ <- (for {
      (author, _, addressed) <- assembleStored(deps, stored)
      activity = OutboundActivity.Delete(activityId(deps), author.id, stored.id, addressed.article.community)
      _ <- OptionT.liftF(distribute(deps, author, addressed, activity))
    } yield ()).value
    _ <- deps.updateDeleted(stored.id, deps.nowMillis())
  } yield ()

  private def revise(deps: Dependencies, stored: FederatedObject): Future[Unit] = (for {
    (author, _, addressed) <- assembleStored(deps, stored)
    activity = OutboundActivity.Update(activityId(deps), addressed.article, deps.nowMillis())
    _ <- OptionT.liftF(distribute(deps, author, addressed, activity))
  } yield ()).value.map(_ => ())

  /** 投稿者がこのサイトのActorのときだけ、保存したレスから投稿を組み立てる */
  private def assembleStored(
      deps: Dependencies,
      stored: FederatedObject
  ): OptionT[Future, (Actor, Post, FederationArticleService.Addressed)] = for {
    author <- OptionT(deps.articles.findActor(stored.actorsId)).filter(_.`type` != ActorType.External)
    number <- OptionT.fromOption[Future](stored.resNo)
    post <- OptionT(deps.findPost(stored.boardId, stored.threadKey, number))
    addressed <- OptionT(FederationArticleService.assemble(deps.articles).run(FederationArticleService.Input(stored, post, author)))
  } yield (author, post, addressed)

  /**
    * Activityを、投稿者のフォロワー、返信先の投稿者、スレッドが属するGroupに配送します
    *
    * このサイトの板のスレッドなら、板のGroup Actorがフォロワーに中継する
    * 中継を読めないサーバ（Misskey、Mastodonなど）のために、返信、編集、削除は投稿者からも板のフォロワーに送る
    * Mastodonは、フォローしていないActorの返信を個人のinboxでしか受け付けないので、sharedInboxは使わない
    *
    * @param deps 依存関係
    * @param author 投稿者
    * @param addressed 投稿と宛先
    * @param activity Activity
    */
  private def distribute(
      deps: Dependencies,
      author: Actor,
      addressed: FederationArticleService.Addressed,
      activity: OutboundActivity
  ): Future[Unit] = for {
    followers <- deps.listInboxes(author.id)
    blocked <- addressed.parentAuthor.fold(Future.successful(false))(parent => deps.isBlocked(parent.id, author.id))
    parents = addressed.parentAuthor.filterNot(_ => blocked).toList.map(deliveryInbox)
    members <- if (addressed.community.isDefined) Future.successful(Vector.empty) else deps.listInboxes(addressed.group.id)
    isThread = activity match {
      case OutboundActivity.Create(_, article) => article.title.isDefined
      case _                                   => false
    }
    readers <-
      if (isThread || addressed.community.isDefined) Future.successful(Vector.empty) else deps.listReaderInboxes(addressed.group.id)
    _ <- deps.send(activity, followers ++ parents ++ addressed.community.toList.map(deliveryInbox) ++ readers)
    _ <- deps.send(OutboundActivity.Relay(activityId(deps), addressed.group.id, activity), members)
  } yield ()

  private def deliveryInbox(actor: Actor): String = actor.sharedInbox.getOrElse(actor.inbox)

  private def activityId(deps: Dependencies): String = deps.articles.site.activity(deps.newId())
}
