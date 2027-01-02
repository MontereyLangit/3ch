package io._3ch.ch3.service.federation

import cats.data.{Kleisli, OptionT}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Actor, ActorFollow, ActorType, FederatedObject, FollowStatus, Post}
import io._3ch.ch3.model.federation.{InboundActivity, LocalActorName, ObjectReference, OutboundActivity, RemoteUrl}
import io._3ch.ch3.service.federation.FederationImportService.Outcome
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 外部サーバから届いたActivityの受信サービス
  */
object FederationInboxService {

  /**
    * 依存関係
    *
    * @param imports 投稿の取り込みの依存関係
    * @param insertFollow フォローの追加
    * @param answerFollow 承認待ちのフォローへの回答の反映（Activity ID、フォローされる側、状態、現在時刻）
    * @param deleteFollow フォローの解除（フォローする側、される側）
    * @param deleteFollows Actorが関わるフォローの解除
    * @param insertBlock ブロックの追加（ブロックする側、される側、現在時刻）
    * @param deleteBlock ブロックの解除（ブロックする側、される側）
    * @param isGone 外部の投稿が元のサーバから削除されたか
    * @param updateDeleted 投稿を削除済みにする（Object ID、削除時刻）
    * @param findPost レスの取得
    * @param listInboxes フォロワーの配送先の取得
    * @param send Activityの配送の予約（Activity、inboxのURL）
    * @param newId 推測できないIDの生成
    */
  final case class Dependencies(
      imports: FederationImportService.Dependencies,
      insertFollow: ActorFollow => Future[Boolean],
      answerFollow: (String, String, FollowStatus, Long) => Future[Boolean],
      deleteFollow: (String, String) => Future[Boolean],
      deleteFollows: String => Future[Unit],
      insertBlock: (String, String, Long) => Future[Boolean],
      deleteBlock: (String, String) => Future[Boolean],
      isGone: String => Future[Boolean],
      updateDeleted: (String, Long) => Future[Boolean],
      findPost: (BoardId, ThreadKey, Int) => Future[Option[Post]],
      listInboxes: String => Future[Vector[String]],
      send: (OutboundActivity, Vector[String]) => Future[Unit],
      newId: () => String
  )

  /**
    * 署名を検証したActivity
    *
    * @param signer 署名したActor
    * @param activity Activity
    * @param json 届いたJSON
    */
  final case class Input(signer: Actor, activity: InboundActivity, json: String)

  /**
    * 受信の結果
    */
  enum Result {

    /** 受け付けた（対象外で何もしなかった場合を含む） */
    case Accepted

    /** 署名したActorに許されない操作か、投稿が多すぎる */
    case Forbidden
  }

  /**
    * 届いたActivityを反映します
    *
    * 同じActivityが何度届いても結果は変わらない
    *
    * @param deps 依存関係
    * @return Activityから結果へのKleisli射
    */
  def receive(deps: Dependencies): Kleisli[Future, Input, Result] = Kleisli { input =>
    val signer = input.signer
    val actors = deps.imports.actors
    val now = actors.nowMillis()
    val accepted = Result.Accepted
    if (input.activity.actor != signer.id) Future.successful(Result.Forbidden)
    else input.activity match {
      case InboundActivity.Follow(_, id, target)    => acceptFollow(deps, signer, id, target).map(_ => accepted)
      case InboundActivity.Unfollow(_, target)      => deps.deleteFollow(signer.id, target).map(_ => accepted)
      case InboundActivity.Answer(_, follow, true)  => deps.answerFollow(follow, signer.id, FollowStatus.Accepted, now).map(_ => accepted)
      case InboundActivity.Answer(_, follow, false) => deps.answerFollow(follow, signer.id, FollowStatus.Rejected, now).map(_ => accepted)
      case InboundActivity.Create(_, post)          => create(deps, input, post)
      case InboundActivity.Update(_, post)          => update(deps, input, post, isShared = false).map(_ => accepted)
      case InboundActivity.Delete(_, id) if id == signer.id => deps.deleteFollows(id).map(_ => accepted)
      case InboundActivity.Delete(_, id)                    => delete(deps, input, id).map(_ => accepted)
      case InboundActivity.Announce(_, shared)              => receiveShared(deps, input, shared).map(_ => accepted)
      case InboundActivity.Block(_, target)                 =>
        if (!actors.site.owns(target)) Future.successful(accepted)
        else actors.findActor(target).flatMap(_.fold(Future.successful(accepted)) { local =>
          for {
            _ <- deps.deleteFollow(signer.id, local.id)
            _ <- deps.deleteFollow(local.id, signer.id)
            _ <- deps.insertBlock(signer.id, local.id, now)
          } yield accepted
        })
      case InboundActivity.Unblock(_, target) => deps.deleteBlock(signer.id, target).map(_ => accepted)
      case InboundActivity.Unsupported(_)     => Future.successful(accepted)
    }
  }

  private def acceptFollow(deps: Dependencies, signer: Actor, id: String, target: String): Future[Unit] = {
    val actors = deps.imports.actors
    if (!actors.site.owns(target) || !RemoteUrl.sameHost(id, signer.id)) Future.unit
    else actors.findActor(target).flatMap(_.fold(Future.unit) { local =>
      deps.imports.isBlocked(local.id, signer.id).flatMap { blocked =>
        if (blocked) Future.unit
        else {
          val now = actors.nowMillis()
          for {
            _ <- deps.insertFollow(ActorFollow(signer.id, local.id, Some(id), FollowStatus.Accepted, now, now))
            _ <- deps.send(OutboundActivity.Accept(activityId(deps), local.id, id, signer.id), Vector(signer.inbox))
          } yield ()
        }
      }
    })
  }

  private def create(deps: Dependencies, input: Input, post: ObjectReference): Future[Result] =
    FederationImportService.importPost(deps.imports).run(FederationImportService.Input(input.signer, post, isShared = false)).flatMap {
      case Outcome.Written(stored, group) =>
        for {
          _ <- relay(deps, stored, group, input.json)
          _ <- if (!stored.resNo.contains(1)) Future.unit
          else deps.listInboxes(group.id).flatMap(deps.send(OutboundActivity.Share(activityId(deps), group.id, stored.id), _))
        } yield Result.Accepted
      case Outcome.Ignored     => Future.successful(Result.Accepted)
      case Outcome.RateLimited => Future.successful(Result.Forbidden)
    }

  private def update(deps: Dependencies, input: Input, post: ObjectReference, isShared: Boolean): Future[Unit] =
    FederationImportService.updatePost(deps.imports).run(FederationImportService.Input(input.signer, post, isShared)).flatMap {
      case Some((stored, group)) if !isShared => relay(deps, stored, group, input.json)
      case _                                  => Future.unit
    }

  /**
    * 投稿の削除を反映します
    *
    * 投稿者か、スレッドが属するGroupが署名していなければ、元のサーバで削除されたことを確かめる
    */
  private def delete(deps: Dependencies, input: Input, id: String): Future[Unit] = {
    val actors = deps.imports.actors
    (for {
      stored <- OptionT(deps.imports.findObject(id)).filter(found => found.deletedAt.isEmpty && !actors.site.owns(found.actorsId))
      number <- OptionT.fromOption[Future](stored.resNo)
      trusted = stored.actorsId == input.signer.id || stored.community.contains(input.signer.id)
      _ <- if (trusted) OptionT.some[Future](()) else OptionT(deps.isGone(id).map(Option.when(_)(())))
      post <- OptionT(deps.findPost(stored.boardId, stored.threadKey, number))
      _ <- OptionT.liftF(deps.imports.replacePost(stored.boardId, stored.threadKey, post.aboned))
      _ <- OptionT.liftF(deps.updateDeleted(id, actors.nowMillis()))
      group <- OptionT(actors.findActor(actors.site.actor(LocalActorName.group(stored.boardId))))
      _ <- OptionT.liftF(if (stored.actorsId == input.signer.id) relay(deps, stored, group, input.json) else Future.unit)
    } yield ()).value.map(_ => ())
  }

  /**
    * 板がフォローしたActorの共有を反映します
    *
    * フォローしていないActorの共有（このサイトの投稿のブーストなど）は対象外
    */
  private def receiveShared(deps: Dependencies, input: Input, shared: Either[String, InboundActivity]): Future[Unit] =
    deps.imports.listFollowerBoards(input.signer.id).flatMap { boards =>
      def share(post: ObjectReference): Future[Unit] =
        FederationImportService.importPost(deps.imports).run(FederationImportService.Input(input.signer, post, isShared = true)).map(_ =>
          ()
        )
      if (boards.isEmpty) Future.unit
      else shared match {
        case Left(id)                                  => share(ObjectReference(id, None))
        case Right(InboundActivity.Create(_, post))    => share(post)
        case Right(InboundActivity.Update(_, post))    => update(deps, input, post, isShared = true)
        case Right(InboundActivity.Delete(_, deleted)) => delete(deps, input, deleted)
        case Right(_)                                  => Future.unit
      }
    }

  /** このサイトの板のスレッドなら、届いたActivityを板のフォロワーに中継する */
  private def relay(deps: Dependencies, stored: FederatedObject, group: Actor, json: String): Future[Unit] =
    if (stored.community.isDefined || group.`type` != ActorType.BoardGroup) Future.unit
    else deps.listInboxes(group.id).flatMap(deps.send(OutboundActivity.RelayReceived(activityId(deps), group.id, json), _))

  private def activityId(deps: Dependencies): String = deps.imports.actors.site.activity(deps.newId())
}
