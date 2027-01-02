package io._3ch.ch3.service.federation

import cats.data.{Kleisli, OptionT}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Actor, ActorType, FederatedObject, Post, PosterLog}
import io._3ch.ch3.model.federation.{
  FederationPolicy, ImportedPost, InboundRatePolicy, LocalActorName, ObjectReference, RemoteObject, RemoteUrl
}
import io._3ch.ch3.model.posting.moderation.{BypassPoster, ModerationDecision, ModerationInput, PostRateSettings}
import io._3ch.ch3.model.posting.{
  GlobalThread, PostFormLimits, ReplyThread, ThreadPosting, ThreadPostingKind, ThreadSnapshot, ThreadWriteResult
}
import io._3ch.ch3.common.model.posting.{DatLineFormatter, PostForm, ThreadWriteRejection, UserInfo}
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 外部サーバの投稿をスレッドに書き込むサービス
  */
object FederationImportService {

  /** 書き込みが途中で止まった投稿を、書き込み直せるようにするまでの時間（ミリ秒） */
  private val ClaimLifetime = 60000L

  /** 投稿者情報を保存する期間（90日） */
  private val PosterLogLifetime = 90L * 24 * 60 * 60 * 1000

  /** 使われていないスレッドキーを探す回数 */
  private val KeyAttempts = 5

  /**
    * 依存関係
    *
    * @param actors 外部Actorの取得の依存関係
    * @param fetchObject 外部サーバからの投稿の取得
    * @param findObject Object IDに対応するレスの取得
    * @param claimObject 投稿の書き込み権の確保（投稿、これより前に確保されたままのものは奪える時刻）。前の確保を奪ったら、その書き込み先を返す
    * @param completeObject 書き込んだレスの記録（Object ID、スレッドキー、レス番号）
    * @param releaseObject 書き込まなかった投稿の書き込み権の解放
    * @param suspendObject 書き込み先を残した書き込み権の解放
    * @param countByActor Actorの投稿数の取得（Actor URI、この時刻以降、スレ立てだけを数えるか）
    * @param listFollowerBoards Actorをフォローした板のGroup Actorの取得（フォローの古い順）
    * @param isBlocked ブロックしているか（ブロックする側、される側）
    * @param hasCap ★を表示するActorか
    * @param boardSettings 板設定の取得
    * @param findThread 返信先のスレッドの取得
    * @param writeThread スレッドへの書き込み
    * @param replacePost レスの差し替え
    * @param checkModeration 規制ルールによる判定
    * @param datDate datの日付欄の生成（Unix秒）
    */
  final case class Dependencies(
      actors: RemoteActorService.Dependencies,
      fetchObject: String => Future[Option[RemoteObject]],
      findObject: String => Future[Option[FederatedObject]],
      claimObject: (FederatedObject, Long) => Future[Option[FederatedObject]],
      completeObject: (String, ThreadKey, Int) => Future[Unit],
      releaseObject: String => Future[Unit],
      suspendObject: String => Future[Unit],
      countByActor: (String, Long, Boolean) => Future[Int],
      listFollowerBoards: String => Future[Vector[Actor]],
      isBlocked: (String, String) => Future[Boolean],
      hasCap: String => Future[Boolean],
      boardSettings: BoardId => Future[BbsSettings],
      findThread: (BoardId, ThreadKey) => Future[Option[ThreadSnapshot]],
      writeThread: ThreadPosting => Future[ThreadWriteResult],
      replacePost: (BoardId, ThreadKey, Post) => Future[Boolean],
      checkModeration: ModerationInput => Future[ModerationDecision],
      datDate: Double => String
  )

  /**
    * 取り込む投稿
    *
    * @param signer 要求に署名したActor
    * @param reference 投稿
    * @param isShared 署名したActorが、他のActorの投稿を共有したものか
    */
  final case class Input(signer: Actor, reference: ObjectReference, isShared: Boolean)

  /**
    * 取り込みの結果
    */
  enum Outcome {

    /**
      * スレッドに書き込んだ
      *
      * @param stored 書き込んだレス
      * @param group 板のGroup Actor
      */
    case Written(stored: FederatedObject, group: Actor)

    /** 対象外の投稿なので何もしなかった */
    case Ignored

    /** 投稿者の投稿が多すぎるので受け付けなかった */
    case RateLimited
  }

  /**
    * 書き込み先
    *
    * @param group 板のGroup Actor
    * @param board 板ID
    * @param parent 返信先のレス（スレ立てならNone）
    * @param community スレッドが属する外部のGroup
    * @param isSubscribed 板がフォローしたActorから届いたスレ立てか
    */
  private final case class Destination(
      group: Actor,
      board: BoardId,
      parent: Option[FederatedObject],
      community: Option[String],
      isSubscribed: Boolean
  )

  /**
    * 書き込む内容
    *
    * @param form 規制の判定と加工を済ませた投稿フォーム
    * @param id 日付の後に出すID
    * @param nameSuffix 名前の後に付ける識別子とスレ主の印
    * @param settings スレ設定で上書きした板設定
    * @param thread 返信先のスレッド（スレ立てならNone）
    */
  private final case class Prepared(form: PostForm, id: String, nameSuffix: String, settings: BbsSettings, thread: Option[ThreadSnapshot])

  /**
    * 外部の投稿をスレッドに書き込みます
    *
    * 取り込み済みの投稿、非公開の投稿、返信先か宛先の板が分からない投稿は対象外
    * 同じ投稿が同時に届いても1度だけ書き込む
    *
    * @param deps 依存関係
    * @return 投稿から結果へのKleisli射
    */
  def importPost(deps: Dependencies): Kleisli[Future, Input, Outcome] = Kleisli { input =>
    val found = for {
      _ <- OptionT.when[Future, Unit](!deps.actors.site.owns(input.reference.id))(())
      _ <- OptionT(deps.findObject(input.reference.id).map(known => Option.when(known.forall(_.resNo.isEmpty))(())))
      (post, author) <- resolvePost(deps, input)
      destination <- resolveDestination(deps, input, post)
      blocked <- OptionT.liftF(
        Future.sequence(Vector(author.id, input.signer.id).distinct.map(deps.isBlocked(destination.group.id, _)))
      )
      if !blocked.contains(true)
    } yield (post, author, destination)
    found.value.flatMap(_.fold(Future.successful(Outcome.Ignored)) { (post, author, destination) =>
      exceedsRate(deps, author, destination).flatMap { limited =>
        if (limited) Future.successful(Outcome.RateLimited)
        else claimAndWrite(deps, post, author, destination)
      }
    })
  }

  /**
    * 編集された投稿の本文をレスに反映します
    *
    * 題名と名前は変えない
    *
    * @param deps 依存関係
    * @return 編集後の投稿から、反映したレスと板のGroup ActorへのKleisli射（対象外ならNone）
    */
  def updatePost(deps: Dependencies): Kleisli[Future, Input, Option[(FederatedObject, Actor)]] = Kleisli { input =>
    (for {
      stored <- OptionT(deps.findObject(input.reference.id)).filter(_.deletedAt.isEmpty)
      number <- OptionT.fromOption[Future](stored.resNo)
      (post, author) <- resolvePost(deps, input)
      if author.id == stored.actorsId
      group <- OptionT(deps.actors.findActor(deps.actors.site.actor(LocalActorName.group(stored.boardId))))
      parent <- OptionT.liftF(post.inReplyTo.fold(Future.successful(Option.empty[FederatedObject]))(deps.findObject))
      destination = Destination(group, stored.boardId, parent, stored.community, isSubscribed = false)
      thread <- OptionT(deps.findThread(stored.boardId, stored.threadKey))
      current <- OptionT.fromOption[Future](thread.posts.find(_.resNo == number))
      if !current.isAboned
      prepared <- prepare(deps, post, author, destination, Some(thread), number)
      _ <- OptionT(
        deps.replacePost(
          stored.boardId,
          stored.threadKey,
          current.copy(message = DatLineFormatter.spaceFirstBreak(prepared.form.message))
        ).map(Option.when(_)(()))
      )
    } yield (stored, group)).value
  }

  /**
    * 投稿の内容と投稿者を確かめます
    *
    * 署名したActorと同じサーバの投稿は埋め込まれた内容を使い、それ以外は元のサーバから取得し直す
    */
  private def resolvePost(deps: Dependencies, input: Input): OptionT[Future, (RemoteObject, Actor)] = {
    val id = input.reference.id
    val embedded = input.reference.embedded.filter(_ => RemoteUrl.sameHost(id, input.signer.id))
    for {
      post <- OptionT(embedded.fold(
        if (RemoteUrl.isFetchable(id, deps.actors.site)) deps.fetchObject(id) else Future.successful(None)
      )(value => Future.successful(Some(value))))
      if post.id == id && RemoteUrl.sameHost(id, post.author) && post.isPublic
      if input.isShared || post.author == input.signer.id
      author <- if (post.author == input.signer.id) OptionT.some[Future](input.signer)
      else OptionT(RemoteActorService.resolve(deps.actors).run(post.author)).filter(_.`type` == ActorType.External)
    } yield (post, author)
  }

  /**
    * 書き込み先を決めます
    *
    * 返信は返信先のレスと同じスレッド、それ以外は宛先の板か、署名したActorをフォローした板の新しいスレッド
    */
  private def resolveDestination(deps: Dependencies, input: Input, post: RemoteObject): OptionT[Future, Destination] = {
    val site = deps.actors.site
    post.inReplyTo match {
      case Some(parentId) =>
        for {
          parent <- OptionT(deps.findObject(parentId)).filter(stored => stored.deletedAt.isEmpty && stored.resNo.isDefined)
          group <- OptionT(deps.actors.findActor(site.actor(LocalActorName.group(parent.boardId))))
        } yield Destination(group, parent.boardId, Some(parent), parent.community, isSubscribed = false)
      case None =>
        val addressed = post.recipients.filter(site.owns).distinct
        def findAddressed(uris: List[String]): Future[Option[Actor]] = uris match {
          case Nil         => Future.successful(None)
          case uri :: rest => deps.actors.findActor(uri).flatMap {
              case Some(actor) if actor.`type` == ActorType.BoardGroup => Future.successful(Some(actor))
              case _                                                   => findAddressed(rest)
            }
        }
        OptionT(findAddressed(addressed.toList)).subflatMap(group =>
          group.boardId.map(Destination(group, _, None, None, isSubscribed = false))
        ).orElse(OptionT(deps.listFollowerBoards(input.signer.id).map(_.headOption)).subflatMap { group =>
          val community = Option.when(input.isShared && post.recipients.contains(input.signer.id))(input.signer.id)
          group.boardId.map(Destination(group, _, None, community, isSubscribed = true))
        })
    }
  }

  private def exceedsRate(deps: Dependencies, author: Actor, destination: Destination): Future[Boolean] = {
    val now = deps.actors.nowMillis()
    def exceeds(policy: InboundRatePolicy, threadsOnly: Boolean): Future[Boolean] =
      deps.countByActor(author.id, now - policy.window, threadsOnly).map(_ >= policy.limit)
    if (destination.isSubscribed) Future.successful(false)
    else exceeds(InboundRatePolicy.Post, threadsOnly = false).flatMap { limited =>
      if (limited || destination.parent.isDefined) Future.successful(limited) else exceeds(InboundRatePolicy.Thread, threadsOnly = true)
    }
  }

  /**
    * 書き込み権を確保し、投稿を書き込みます
    *
    * 書き込みを始めた後の失敗では、書き込めたか分からないので書き込み先を残す
    * 届き直した投稿は同じ書き込み先から始めるので、保存済みのレスがあれば二重に書き込まない
    */
  private def claimAndWrite(deps: Dependencies, post: RemoteObject, author: Actor, destination: Destination): Future[Outcome] = {
    val now = deps.actors.nowMillis()
    val opened = ThreadKey.create(now / 1000).toOption
    destination.parent.map(_.threadKey).orElse(opened).fold(Future.successful(Outcome.Ignored)) { key =>
      val requested = FederatedObject(post.id, author.id, destination.board, key, None, destination.community, now, None)
      deps.claimObject(requested, now - ClaimLifetime).flatMap(_.fold(Future.successful(Outcome.Ignored)) { claimed =>
        val written = for {
          placed <- OptionT(relocate(deps, destination, claimed.boardId))
          prepared <- open(deps, post, author, placed)
          (key, number) <- OptionT(append(deps, post.id, author, placed.board, claimed.threadKey, prepared, KeyAttempts))
          _ <- OptionT.liftF(deps.completeObject(post.id, key, number))
        } yield Outcome.Written(claimed.copy(threadKey = key, resNo = Some(number)), placed.group)
        // 前に確保した書き込み先を引き継いだ投稿は、そこに書き込み済みかもしれないので残す
        def refuse(): Future[Unit] = if (claimed == requested) deps.releaseObject(post.id) else deps.suspendObject(post.id)
        written.value.recoverWith { case NonFatal(error) =>
          deps.suspendObject(post.id).transformWith(_ => Future.failed(error))
        }.flatMap(_.fold(refuse().map(_ => Outcome.Ignored))(Future.successful))
      })
    }
  }

  /**
    * 書き込み先を、最初に書き込み権を確保した板に合わせます
    */
  private def relocate(deps: Dependencies, destination: Destination, board: BoardId): Future[Option[Destination]] =
    if (destination.board == board) Future.successful(Some(destination))
    else deps.actors.findActor(deps.actors.site.actor(LocalActorName.group(board)))
      .map(_.map(group => destination.copy(group = group, board = board)))

  /**
    * 返信先のスレッドを読み、書き込む内容を整えます
    */
  private def open(deps: Dependencies, post: RemoteObject, author: Actor, destination: Destination): OptionT[Future, Prepared] = for {
    thread <- destination.parent.fold(OptionT.some[Future](Option.empty[ThreadSnapshot])) { parent =>
      OptionT(deps.findThread(parent.boardId, parent.threadKey))
        .subflatMap(found => ReplyThread.open(Some(found), parent.boardId.value, parent.threadKey.value.toString).toOption)
        .filter(_ => GlobalThread.postingError(parent.threadKey.value.toString, false, false).isEmpty).map(Option(_))
    }
    prepared <- prepare(deps, post, author, destination, thread, thread.fold(1)(_.nextNumber))
  } yield prepared

  /**
    * 投稿を整え、受信の設定、規制ルール、入力欄の上限を判定します
    */
  private def prepare(
      deps: Dependencies,
      post: RemoteObject,
      author: Actor,
      destination: Destination,
      thread: Option[ThreadSnapshot],
      number: Int
  ): OptionT[Future, Prepared] = for {
    board <- OptionT.liftF(deps.boardSettings(destination.board))
    settings = thread.fold(board)(found => board.merged(found.settings))
    if FederationPolicy.accepts(settings, post)
    starred <- OptionT.liftF(deps.hasCap(author.id))
    layout = ImportedPost.Layout(
      LocalActorName.group(destination.board),
      settings.int("BBS_NAME_COUNT", "64").toInt,
      settings.int("BBS_SUBJECT_COUNT", "64").toInt,
      destination.parent.flatMap(_.resNo),
      starred,
      isOwnerHost = thread.forall(_.creatorLog.flatMap(_.actorId).exists(RemoteUrl.sameHost(_, author.id)))
    )
    content <- OptionT.fromOption[Future](ImportedPost.convert(post, author, layout))
    key = thread.fold("")(_ => destination.parent.fold("")(_.threadKey.value.toString))
    form = PostForm(content.name, "", content.message, content.subject, destination.board.value, key)
    host = content.id.stripPrefix("ID:")
    poster = UserInfo("", host, "", "", "", "", "", "")
    decision <- OptionT.liftF(deps.checkModeration(ModerationInput(form, poster, BypassPoster(false), "", number.toDouble, settings)))
    passed <- OptionT.fromOption[Future](decision match {
      case ModerationDecision.Pass(checked) => Some(checked)
      case ModerationDecision.Deny(_, _)    => None
    })
    sized <- OptionT.fromOption[Future](PostFormLimits.check(passed, settings, number, false).toOption)
  } yield Prepared(sized, content.id, content.nameSuffix, settings, thread)

  private def append(
      deps: Dependencies,
      id: String,
      author: Actor,
      board: BoardId,
      key: ThreadKey,
      prepared: Prepared,
      attempts: Int
  ): Future[Option[(ThreadKey, Int)]] = {
    val now = deps.actors.nowMillis()
    val form = prepared.form
    val title = prepared.thread.map(_.title).orElse(ThreadTitle.create(form.subject).toOption)
    title.fold(Future.successful(None)) { subject =>
      val number = prepared.thread.fold(1)(_.nextNumber)
      val creator = Option.when(prepared.thread.isEmpty)(prepared.id)
      val posting = ThreadPosting(
        boardId = board,
        threadKey = key,
        title = subject,
        createrId = creator,
        sage = false,
        kind = prepared.thread.fold(ThreadPostingKind.Create(PostRateSettings.copiedToThread(prepared.settings), None))(
          ThreadPostingKind.Reply(_)
        ),
        post = Post(
          resNo = number,
          name = form.name + prepared.nameSuffix,
          mail = "",
          date = deps.datDate(math.floor(now / 1000.0)),
          id = prepared.id,
          message = DatLineFormatter.spaceFirstBreak(form.message),
          subject = Option.when(prepared.thread.isEmpty)(subject.withCreator(creator)),
          createdAt = now,
          objectId = Some(id)
        ),
        log = posterLog(author, number, now),
        userAgent = "",
        rateLimit = None
      )
      deps.writeThread(posting).flatMap {
        case ThreadWriteResult.Written(written, _) =>
          Future.successful(Some((key, written)))
        case ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey) if prepared.thread.isEmpty && attempts > 1 =>
          ThreadKey.create(key.value + 1).fold(_ => Future.successful(None), append(deps, id, author, board, _, prepared, attempts - 1))
        case _ => Future.successful(None)
      }
    }
  }

  private def posterLog(author: Actor, number: Int, now: Long): PosterLog = PosterLog(
    resNo = number,
    accountId = None,
    sessionsId = None,
    actorId = Some(author.id),
    ip = None,
    clientPort = None,
    serverIp = None,
    serverPort = None,
    asn = None,
    country = None,
    region = None,
    devicesId = None,
    userAgent = None,
    createdAt = now,
    expiresAt = now + PosterLogLifetime
  )
}
