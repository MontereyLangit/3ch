package io._3ch.ch3.service.federation

import cats.data.Kleisli
import io._3ch.ch3.model.entity.{Actor, ActorKey, ActorType, Board}
import io._3ch.ch3.model.federation.{FederationSite, LocalActorName}
import io._3ch.ch3.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * このサイトのActorの作成サービス
  *
  * 作成済みのActorは変えず、足りないActorと署名鍵だけを作るので、失敗しても同じ登録を繰り返せば完了する
  */
object FederationActorService {

  /**
    * 作成した署名鍵
    *
    * @param publicKey 公開鍵（PEM）
    * @param privateKeyEncrypted 暗号化した秘密鍵
    */
  final case class KeyPair(publicKey: String, privateKeyEncrypted: Vector[Byte])

  /**
    * 依存関係
    *
    * @param site このサイト
    * @param findByBoard 板のActorの取得
    * @param findByAccount アカウントの公開Actorの取得
    * @param insertActor Actorの追加
    * @param findActiveKey Actorの有効な署名鍵の取得
    * @param insertKey 署名鍵の追加
    * @param generateKey 署名鍵の生成
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      site: FederationSite,
      findByBoard: (BoardId, ActorType) => Future[Option[Actor]],
      findByAccount: String => Future[Option[Actor]],
      insertActor: Actor => Future[Unit],
      findActiveKey: String => Future[Option[ActorKey]],
      insertKey: ActorKey => Future[Unit],
      generateKey: () => Future[KeyPair],
      nowMillis: () => Long
  )

  /**
    * 板のGroup Actorと匿名Actorを作ります
    *
    * @param deps 依存関係
    * @return 登録した板から完了へのKleisli射
    */
  def createBoardActors(deps: Dependencies): Kleisli[Future, Board, Unit] = Kleisli { board =>
    def ensure(kind: ActorType, username: String, name: String): Future[Unit] =
      deps.findByBoard(board.boardId, kind).flatMap(create(deps, _, local(deps, kind, username, name).copy(boardId = Some(board.boardId))))
    for {
      _ <- ensure(ActorType.BoardGroup, LocalActorName.group(board.boardId), board.title)
      _ <- ensure(
        ActorType.BoardAnonymous,
        LocalActorName.anonymous(board.boardId),
        board.settingTxt.orElse("BBS_NONAME_NAME", "名無しさん＠３ちゃんねる")
      )
    } yield ()
  }

  /**
    * アカウントの公開Actorを作ります
    *
    * @param deps 依存関係
    * @return 内部アカウントIDとユーザー名から完了へのKleisli射
    */
  def createPublicActor(deps: Dependencies): Kleisli[Future, (String, String), Unit] = Kleisli { (accountId, username) =>
    deps.findByAccount(accountId)
      .flatMap(create(deps, _, local(deps, ActorType.Public, username, username).copy(accountsId = Some(accountId))))
  }

  private def create(deps: Dependencies, found: Option[Actor], initial: Actor): Future[Unit] = {
    val actor = found.getOrElse(initial)
    for {
      _ <- if (found.isDefined) Future.unit else deps.insertActor(actor)
      key <- deps.findActiveKey(actor.id)
      _ <- if (key.isDefined) Future.unit
      else deps.generateKey().flatMap { pair =>
        deps.insertKey(ActorKey(
          s"${actor.id}#main-key",
          actor.id,
          pair.publicKey,
          Some(pair.privateKeyEncrypted),
          deps.nowMillis(),
          None
        ))
      }
    } yield ()
  }

  private def local(deps: Dependencies, kind: ActorType, username: String, name: String): Actor = {
    val id = deps.site.actor(username)
    val now = deps.nowMillis()
    Actor(
      id = id,
      `type` = kind,
      accountsId = None,
      boardId = None,
      preferredUsername = Some(username),
      name = Some(name),
      inbox = s"${id}inbox/",
      sharedInbox = Some(deps.site.sharedInbox),
      outbox = Some(s"${id}outbox/"),
      followers = Some(s"${id}followers/"),
      following = Some(s"${id}following/"),
      documentJson = None,
      fetchedAt = None,
      createdAt = now,
      updatedAt = now
    )
  }
}
