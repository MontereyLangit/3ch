package io._3ch.ch3.service.federation

import cats.data.{EitherT, Kleisli}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Actor, ActorFollow, ActorType, FollowStatus}
import io._3ch.ch3.model.federation.OutboundActivity
import io._3ch.ch3.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板から外部Actorへのフォローとブロックの管理サービス
  *
  * LemmyはGroupからのフォローを受け付けないので、フォローは板の匿名Actorが行い、ブロックは板のGroup Actorに保存する
  */
object FederationRelationService {

  /**
    * 依存関係
    *
    * @param actors 外部Actorの取得の依存関係
    * @param findByBoard 板のActorの取得
    * @param fetchActorId アカウント名（ユーザー名、ホスト名）からのActor URIの取得
    * @param listFollowing フォローの取得
    * @param listBlocked ブロックしたActor URIの取得
    * @param insertFollow フォローの追加
    * @param deleteFollow フォローの解除（フォローする側、される側）
    * @param insertBlock ブロックの追加（ブロックする側、される側、現在時刻）
    * @param deleteBlock ブロックの解除（ブロックする側、される側）
    * @param send Activityの配送の予約（Activity、inboxのURL）
    * @param newId 推測できないIDの生成
    */
  final case class Dependencies(
      actors: RemoteActorService.Dependencies,
      findByBoard: (BoardId, ActorType) => Future[Option[Actor]],
      fetchActorId: (String, String) => Future[Option[String]],
      listFollowing: String => Future[Vector[ActorFollow]],
      listBlocked: String => Future[Vector[String]],
      insertFollow: ActorFollow => Future[Boolean],
      deleteFollow: (String, String) => Future[Boolean],
      insertBlock: (String, String, Long) => Future[Boolean],
      deleteBlock: (String, String) => Future[Boolean],
      send: (OutboundActivity, Vector[String]) => Future[Unit],
      newId: () => String
  )

  /**
    * 板から外部Actorへの操作
    */
  enum Action {

    /** フォロー */
    case Follow

    /** フォローの解除 */
    case Unfollow

    /** ブロック */
    case Block

    /** ブロックの解除 */
    case Unblock
  }

  /**
    * 操作を受け付けない理由
    */
  enum Rejection {

    /** 板のActorが無い */
    case BoardMissing

    /** 外部Actorを取得できない */
    case ActorUnavailable
  }

  /**
    * 板の操作の入力
    *
    * @param board 板ID
    * @param target 外部ActorのURIか、@から始まるアカウント名
    * @param action 操作
    */
  final case class Input(board: BoardId, target: String, action: Action)

  /**
    * 板のフォローとブロック
    *
    * @param handle 板のアカウント名
    * @param following フォロー
    * @param blocked ブロックしたActor URI
    */
  final case class Relations(handle: String, following: Vector[ActorFollow], blocked: Vector[String])

  private val Handle = "@?([A-Za-z0-9_.-]+)@([A-Za-z0-9.-]+(?::[0-9]{1,5})?)".r

  /**
    * 板のフォローとブロックを取得します
    *
    * @param deps 依存関係
    * @return 板IDからフォローとブロックへのKleisli射（板のActorが無ければNone）
    */
  def list(deps: Dependencies): Kleisli[Future, BoardId, Option[Relations]] = Kleisli { board =>
    findBoardActors(deps, board).flatMap(_.fold(Future.successful(Option.empty[Relations])) { actors =>
      for {
        following <- deps.listFollowing(actors.follower.id)
        blocked <- deps.listBlocked(actors.group.id)
      } yield Some(Relations(s"@${actors.group.preferredUsername.getOrElse("")}@${deps.actors.site.host}", following, blocked))
    })
  }

  /**
    * 板から外部Actorへのフォローとブロックを変更します
    *
    * フォローの申請を送り直しても、承認の状態は変えない
    *
    * @param deps 依存関係
    * @return 操作から結果へのKleisli射
    */
  def change(deps: Dependencies): Kleisli[Future, Input, Either[Rejection, Unit]] = Kleisli { input =>
    (for {
      board <- EitherT.fromOptionF[Future, Rejection, BoardActors](findBoardActors(deps, input.board), Rejection.BoardMissing)
      target <- EitherT.fromOptionF[Future, Rejection, Actor](resolveTarget(deps, input.target.trim), Rejection.ActorUnavailable)
      _ <- EitherT.liftF[Future, Rejection, Unit](input.action match {
        case Action.Follow   => follow(deps, board.follower, target)
        case Action.Unfollow => unfollow(deps, board.follower, target)
        case Action.Block    => block(deps, board, target)
        case Action.Unblock  => deps.deleteBlock(board.group.id, target.id).map(_ => ())
      })
    } yield ()).value
  }

  /**
    * 板のActor
    *
    * @param group 板のGroup Actor
    * @param follower フォローに使う板の匿名Actor
    */
  private final case class BoardActors(group: Actor, follower: Actor)

  private def findBoardActors(deps: Dependencies, board: BoardId): Future[Option[BoardActors]] = for {
    group <- deps.findByBoard(board, ActorType.BoardGroup)
    follower <- deps.findByBoard(board, ActorType.BoardAnonymous)
  } yield group.zip(follower).map(BoardActors(_, _))

  private def resolveTarget(deps: Dependencies, text: String): Future[Option[Actor]] = {
    val id = text match {
      case Handle(username, host) => deps.fetchActorId(username, host.toLowerCase)
      case uri                    => Future.successful(Some(uri))
    }
    id.flatMap(_.fold(Future.successful(Option.empty[Actor]))(RemoteActorService.resolve(deps.actors).run))
      .map(_.filter(_.`type` == ActorType.External))
  }

  private def follow(deps: Dependencies, follower: Actor, target: Actor): Future[Unit] = {
    val now = deps.actors.nowMillis()
    val initial = activityId(deps)
    for {
      _ <- deps.insertFollow(ActorFollow(follower.id, target.id, Some(initial), FollowStatus.Pending, now, now))
      stored <- deps.listFollowing(follower.id)
      id = stored.find(_.followingId == target.id).flatMap(_.activityId).getOrElse(initial)
      _ <- deps.send(OutboundActivity.Follow(id, follower.id, target.id), Vector(target.inbox))
    } yield ()
  }

  private def unfollow(deps: Dependencies, follower: Actor, target: Actor): Future[Unit] =
    deps.listFollowing(follower.id).map(_.find(_.followingId == target.id).flatMap(_.activityId)).flatMap(_.fold(Future.unit) { follow =>
      for {
        _ <- deps.send(OutboundActivity.Unfollow(activityId(deps), follower.id, target.id, follow), Vector(target.inbox))
        _ <- deps.deleteFollow(follower.id, target.id)
      } yield ()
    })

  /** ブロックはこのサイトでの受け付けの拒否だけに使い、相手には送らない */
  private def block(deps: Dependencies, board: BoardActors, target: Actor): Future[Unit] = for {
    _ <- unfollow(deps, board.follower, target)
    _ <- deps.deleteFollow(target.id, board.group.id)
    _ <- deps.insertBlock(board.group.id, target.id, deps.actors.nowMillis())
  } yield ()

  private def activityId(deps: Dependencies): String = deps.actors.site.activity(deps.newId())
}
