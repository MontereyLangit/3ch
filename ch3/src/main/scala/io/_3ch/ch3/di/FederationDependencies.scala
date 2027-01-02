package io._3ch.ch3.di

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.model.auth.AccountIcon
import io._3ch.ch3.model.entity.{ActorKey, Board}
import io._3ch.ch3.model.federation.{FederationSite, LocalPost, RemoteUrl}
import io._3ch.ch3.repository.impl.*
import io._3ch.ch3.service.BoardService
import io._3ch.ch3.service.federation.*
import io._3ch.ch3.service.posting.ports.Clock
import io._3ch.ch3.service.posting.{PostingModeration, ReplyThreadService, ThreadWriteService}
import io._3ch.ch3.util.{AuthCrypto, HttpSigner}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}
import cats.instances.future.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

/**
  * 連合のApplication Serviceの依存の組み立て
  *
  * @param env Workersの実行環境
  * @param site このサイト
  * @param crypto 秘密鍵の暗号化に使う暗号処理
  */
private[ch3] final class FederationDependencies private (env: WorkerEnv, val site: FederationSite, crypto: AuthCrypto) {
  import FederationDependencies.PrivateKeyPurpose

  private val nowMillis: () => Long = () => js.Date.now().toLong

  private val send = DeliveryRepository.enqueue(env, nowMillis, RemoteUrl.isFetchable(_, site))

  private val findPost = (board: BoardId, key: ThreadKey, number: Int) =>
    PostRepository.listPostsBetween(env)(board, key, number, number).map(_.headOption)

  /** 外部サーバからの取得に使う鍵 */
  private val fetchKey: () => Future[Option[SigningKey]] = () => ActorKeyRepository.findFetchKey(env)().flatMap(openKey)

  /** 外部Actorの取得の依存関係 */
  private val remoteActors: RemoteActorService.Dependencies = RemoteActorService.Dependencies(
    site = site,
    findActor = ActorRepository.find(env),
    fetchActor = RemoteDocumentRepository.fetchActor(fetchKey),
    saveActor = (remote, now) =>
      ActorRepository.upsertExternal(env)(remote.toActor(now)).flatMap { saved =>
        if (saved) ActorKeyRepository.upsertExternal(env)(remote.toKey(now)) else Future.successful(false)
      },
    nowMillis = nowMillis
  )

  /** 投稿の変換の依存関係 */
  private val articles: FederationArticleService.Dependencies = FederationArticleService.Dependencies(
    site = site,
    findActor = ActorRepository.find(env),
    findByBoard = ActorRepository.findByBoard(env),
    findByPost = FederatedObjectRepository.findByPost(env)
  )

  /** このサイトのActorの作成の依存関係 */
  val actors: FederationActorService.Dependencies = FederationActorService.Dependencies(
    site = site,
    findByBoard = ActorRepository.findByBoard(env),
    findByAccount = ActorRepository.findByAccount(env),
    insertActor = ActorRepository.insert(env),
    findActiveKey = ActorKeyRepository.findActive(env),
    insertKey = ActorKeyRepository.insert(env),
    generateKey = () =>
      for {
        pair <- HttpSigner.generateKey()
        sealedKey <- crypto.seal(PrivateKeyPurpose, pair.privateKey)
      } yield FederationActorService.KeyPair(pair.publicKey, sealedKey.map(_.toByte).toVector),
    nowMillis = nowMillis
  )

  /** 署名の検証の依存関係 */
  val signatures: FederationSignatureService.Dependencies = FederationSignatureService.Dependencies(
    actors = remoteActors,
    findKey = ActorKeyRepository.find(env),
    digest = HttpSigner.digest,
    verify = HttpSigner.verify
  )

  /** このサイトの投稿の配送の依存関係 */
  val publishing: FederationPublishService.Dependencies = FederationPublishService.Dependencies(
    articles = articles,
    findByAccount = ActorRepository.findByAccount(env),
    insertObject = FederatedObjectRepository.insert(env),
    updateDeleted = FederatedObjectRepository.updateDeleted(env),
    updateThreadDeleted = FederatedObjectRepository.updateThreadDeleted(env),
    updateThreadPlace = FederatedObjectRepository.updateThreadPlace(env),
    findPost = findPost,
    listInboxes = ActorRelationRepository.listInboxes(env),
    listReaderInboxes = ActorRelationRepository.listReaderInboxes(env),
    isBlocked = ActorRelationRepository.isBlocked(env),
    send = send,
    newId = () => AuthCrypto.randomId(),
    nowMillis = nowMillis
  )

  /** 外部サーバに公開する文書の依存関係 */
  val documents: FederationDocumentService.Dependencies = FederationDocumentService.Dependencies(
    articles = articles,
    findLocal = ActorRepository.findLocal(env),
    findActiveKey = ActorKeyRepository.findActive(env),
    findBoard = BoardRepository.find(env),
    findIcon = AccountIconRepository.findName(env)(_).map(_.map(AccountIcon.path)),
    findObject = FederatedObjectRepository.find(env),
    listThreads = FederatedObjectRepository.listThreads(env),
    listByActor = FederatedObjectRepository.listByActor(env),
    countThreads = FederatedObjectRepository.countThreads(env),
    countObjects = FederatedObjectRepository.countObjects(env),
    countFollowers = ActorRelationRepository.countFollowers(env),
    countFollowing = ActorRelationRepository.countFollowing(env),
    findPost = findPost
  )

  /** 板のフォローとブロックの依存関係 */
  val relations: FederationRelationService.Dependencies = FederationRelationService.Dependencies(
    actors = remoteActors,
    findByBoard = ActorRepository.findByBoard(env),
    fetchActorId = (username, host) =>
      if (RemoteUrl.isFetchable(s"https://$host/", site)) RemoteDocumentRepository.fetchActorId(username, host)
      else Future.successful(None),
    listFollowing = ActorRelationRepository.listFollowing(env),
    listBlocked = ActorRelationRepository.listBlocked(env),
    insertFollow = ActorRelationRepository.insertFollow(env),
    deleteFollow = ActorRelationRepository.deleteFollow(env),
    insertBlock = ActorRelationRepository.insertBlock(env),
    deleteBlock = ActorRelationRepository.deleteBlock(env),
    send = send,
    newId = () => AuthCrypto.randomId()
  )

  /**
    * 受信の依存関係を組み立てます
    *
    * @param runInBackground 応答を返した後も続く処理にする関数
    * @return 依存関係
    */
  def inbox(runInBackground: Future[Unit] => Unit): FederationInboxService.Dependencies = {
    val replyThread = ReplyThreadService.find(ServiceDependencies.replyThread(env))
    FederationInboxService.Dependencies(
      imports = FederationImportService.Dependencies(
        actors = remoteActors,
        fetchObject = RemoteDocumentRepository.fetchObject(fetchKey),
        findObject = FederatedObjectRepository.find(env),
        claimObject = FederatedObjectRepository.claim(env),
        completeObject = FederatedObjectRepository.complete(env),
        releaseObject = FederatedObjectRepository.release(env),
        suspendObject = FederatedObjectRepository.suspend(env),
        countByActor = FederatedObjectRepository.countByActor(env),
        listFollowerBoards = ActorRelationRepository.listFollowerBoards(env),
        isBlocked = ActorRelationRepository.isBlocked(env),
        hasCap = ActorRepository.hasCap(env),
        boardSettings = BoardService.board(ServiceDependencies.board(env)).map(_.settingTxt).run,
        findThread = (board, key) => replyThread.run((board, key)),
        writeThread = ThreadWriteService.write(ServiceDependencies.threadWrite(env, runInBackground)).run,
        replacePost = PostRepository.replacePost(env),
        checkModeration = PostingModeration.check(_, ModerationRuleRepository.read(env)(_)),
        datDate = Clock.system.datDate
      ),
      insertFollow = ActorRelationRepository.insertFollow(env),
      answerFollow = ActorRelationRepository.answerFollow(env),
      deleteFollow = ActorRelationRepository.deleteFollow(env),
      deleteFollows = ActorRelationRepository.deleteFollows(env),
      insertBlock = ActorRelationRepository.insertBlock(env),
      deleteBlock = ActorRelationRepository.deleteBlock(env),
      isGone = id =>
        if (RemoteUrl.isFetchable(id, site)) RemoteDocumentRepository.isGone(fetchKey)(id) else Future.successful(false),
      updateDeleted = FederatedObjectRepository.updateDeleted(env),
      findPost = findPost,
      listInboxes = ActorRelationRepository.listInboxes(env),
      send = send,
      newId = () => AuthCrypto.randomId()
    )
  }

  /** 予約したActivityの配送の依存関係 */
  val delivery: FederationDeliveryService.Dependencies = FederationDeliveryService.Dependencies(
    findActivity = DeliveryRepository.findActivity(env),
    submit = (actorId, target, json) =>
      ActorKeyRepository.findActive(env)(actorId).flatMap(_.fold(Future.successful(Option.empty[SigningKey]))(openKey)).flatMap {
        case Some(key) => RemoteDocumentRepository.submitActivity(key)(target, json)
        case None      => Future.failed(new IllegalStateException("signing key is unavailable"))
      }
  )

  /** 秘密鍵を復号する。このサイトの鍵でないか、AUTH_SECRETが変わっていればNone */
  private def openKey(key: ActorKey): Future[Option[SigningKey]] =
    key.privateKeyEncrypted.fold(Future.successful(Option.empty[SigningKey])) { bytes =>
      crypto.open(PrivateKeyPurpose, bytes.map(byte => (byte & 0xff).toChar).mkString).map(_.map(SigningKey(key.id, _)))
    }

  private def openKey(key: Option[ActorKey]): Future[Option[SigningKey]] =
    key.fold(Future.successful(Option.empty[SigningKey]))(openKey(_))
}

/**
  * 連合の依存の生成と、他の機能からの呼び出し
  *
  * 連合の失敗で、投稿、板の登録、アカウントの登録を失敗させない
  */
private[ch3] object FederationDependencies {

  /** 秘密鍵の暗号化の用途。変えると保存済みの鍵を使えなくなる */
  private val PrivateKeyPurpose = "activitypub-private-key"

  /**
    * 実行環境から依存を組み立てます
    *
    * ACTIVITYPUB_ORIGINが無いか不正な場合と、秘密鍵を暗号化できない場合は連合しないので、None
    *
    * @param env Workersの実行環境
    * @return 連合の依存
    */
  def from(env: WorkerEnv): Option[FederationDependencies] = for {
    site <- env.ACTIVITYPUB_ORIGIN.toOption.flatMap(FederationSite.parse)
    auth <- AuthDependencies.from(env)
  } yield new FederationDependencies(env, site, auth.crypto)

  /**
    * 投稿を配送します
    *
    * @param env Workersの実行環境
    * @param post 投稿
    */
  def publish(env: WorkerEnv)(post: LocalPost): Future[Unit] =
    whenEnabled(env, "publish")(deps => FederationPublishService.publish(deps.publishing).run(post))

  /**
    * 管理画面での操作を、配送した投稿に反映します
    *
    * @param env Workersの実行環境
    * @param input 操作
    */
  def moderate(env: WorkerEnv)(input: FederationPublishService.ModerationInput): Future[Unit] =
    whenEnabled(env, "moderate")(deps => FederationPublishService.moderate(deps.publishing).run(input))

  /**
    * 板を追加し、板のActorを作ります
    *
    * 板が既にあれば、足りないActorだけを作る
    *
    * @param env Workersの実行環境
    * @param board 板
    * @return 板を追加したか
    */
  def insertBoard(env: WorkerEnv)(board: Board): Future[Boolean] = BoardRepository.insert(env)(board).flatMap { inserted =>
    whenEnabled(env, "board_actors")(deps => FederationActorService.createBoardActors(deps.actors).run(board)).map(_ => inserted)
  }

  /**
    * アカウントの公開Actorを作ります
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param username ユーザー名
    */
  def createPublicActor(env: WorkerEnv)(accountId: String, username: String): Future[Unit] =
    whenEnabled(env, "public_actor")(deps => FederationActorService.createPublicActor(deps.actors).run((accountId, username)))

  /** 例外の内容には内部の識別子が入りうるので、失敗した処理の名前だけを残す */
  private def whenEnabled(env: WorkerEnv, operation: String)(f: FederationDependencies => Future[Unit]): Future[Unit] =
    from(env).fold(Future.unit)(deps => Future.unit.flatMap(_ => f(deps))).recover { case NonFatal(_) =>
      js.Dynamic.global.console.error(s"""{"event":"federation_failed","operation":"$operation"}""")
      ()
    }
}
