package io._3ch.ch3.handler.federation

import io._3ch.ch3.di.FederationDependencies
import io._3ch.ch3.di.PostingDependencies
import io._3ch.ch3.util.Responses
import hx4s.annotation.route
import io._3ch.ch3.external.cloudflare.{QueueBatch, QueueMessage, WorkerEnv}
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Request, Response, TextEncoder, URL}
import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.model.federation.{InboundActivity, SignatureRejection, SignedRequest}
import io._3ch.ch3.repository.impl.DeliveryRepository
import io._3ch.ch3.service.federation.*
import io._3ch.ch3.service.federation.FederationDocumentService.{Document, Relation}
import io._3ch.ch3.util.{ActivityDecoder, ActivityEncoder}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.util.control.NonFatal

/**
  * ActivityPubのハンドラ
  *
  * 連合しない環境ではどのパスも404を返す
  * URLと応答の形は docs/bd/ActivityPub_Threadiverse_Textboard.md を参照
  */
private[ch3] object FederationHandler {

  /** 受け付ける本文の最大の文字数 */
  private val MaxBodyLength = 1048576

  private val ActivityJson = "application/activity+json; charset=utf-8"

  /**
    * Actorの公開情報
    *
    * Actorが無い -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> Actor | 失敗 -> エラー)
    */
  @route("ap/actors/[name]/index")
  @JSExportTopLevel("federationActorHandler", "server")
  def actor(c: HonoContextFacade): js.Promise[Response] = serve(c) { deps =>
    FederationDocumentService.findProfile(deps.documents).run(name(c))
      .map(_.fold(missing)(profile => Responses.response(ActivityEncoder.encodeActor(profile), 200, headers(ActivityJson))))
  }

  /**
    * Actorの最近の投稿
    *
    * 板のGroup Actorでは最近のスレッドを中継した形で返します
    * Actorが無い -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 投稿の一覧 | 失敗 -> エラー)
    */
  @route("ap/actors/[name]/outbox/index")
  @JSExportTopLevel("federationOutboxHandler", "server")
  def outbox(c: HonoContextFacade): js.Promise[Response] = serve(c) { deps =>
    for {
      profile <- FederationDocumentService.findProfile(deps.documents).run(name(c))
      found <- FederationDocumentService.findOutbox(deps.documents).run(name(c))
    } yield (for {
      owner <- profile
      outbox <- found
    } yield Responses.response(
      ActivityEncoder.encodeOutbox(owner.outbox, Option.when(owner.isGroup)(owner.id), outbox.total, outbox.articles),
      200,
      headers(ActivityJson)
    )).getOrElse(missing)
  }

  /**
    * Actorのフォロワーの数
    *
    * Actorが無い -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 件数だけのコレクション | 失敗 -> エラー)
    */
  @route("ap/actors/[name]/followers/index")
  @JSExportTopLevel("federationFollowersHandler", "server")
  def followers(c: HonoContextFacade): js.Promise[Response] = countRelations(c, Relation.Followers)

  /**
    * Actorのフォローの数
    *
    * Actorが無い -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 件数だけのコレクション | 失敗 -> エラー)
    */
  @route("ap/actors/[name]/following/index")
  @JSExportTopLevel("federationFollowingHandler", "server")
  def following(c: HonoContextFacade): js.Promise[Response] = countRelations(c, Relation.Following)

  /**
    * レスに対応する投稿
    *
    * 連合していないレス -> 404
    * 削除済みのレス -> 410
    * Lemmyにはスレッドを題名付きのPageで返す
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 投稿 | 失敗 -> エラー)
    */
  @route("ap/objects/[bbs]/[key]/[res]/index")
  @JSExportTopLevel("federationObjectHandler", "server")
  def article(c: HonoContextFacade): js.Promise[Response] = serve(c) { deps =>
    val id = deps.site.origin + new URL(c.request.url).pathname
    FederationDocumentService.findArticle(deps.documents).run(id).map {
      case None                              => missing
      case Some(Document.Deleted)            => Responses.response(ActivityEncoder.encodeTombstone(id), 410, headers(ActivityJson))
      case Some(Document.Published(article)) =>
        // Lemmyは題名付きのPageしかスレッドとして読めず、MisskeyとMastodonは題名があると本文の表示を変える
        val isPage = Option(c.request.headers.get("User-Agent")).exists(_.startsWith("Lemmy/"))
        val response = Responses.response(ActivityEncoder.encodeArticle(article, isPage), 200, headers(ActivityJson))
        response.headers.append("Vary", "User-Agent")
        response
    }
  }

  /**
    * 全Actorに共通のinbox
    *
    * 署名を検証し、届いたActivityを反映します
    * 本文がActivityでない -> 400
    * 署名を検証できない -> 401
    * 許されない操作と、多すぎる投稿 -> 403（429では、送り終えるまで他の配送も止めるサーバがある）
    * 本文が長すぎる -> 413
    * 処理の失敗 -> 503
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 202 | 失敗 -> エラー)
    */
  @route("ap/inbox/index", "POST")
  @JSExportTopLevel("federationSharedInboxHandler", "server")
  def sharedInbox(c: HonoContextFacade): js.Promise[Response] =
    serve(c)(receive(c.request, _, PostingDependencies.runInBackground(c.executionCtx)))

  /**
    * Actorごとのinbox
    *
    * Activityに宛先が入っているので、共通のinboxと同じ処理をします
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 202 | 失敗 -> エラー)
    */
  @route("ap/actors/[name]/inbox/index", "POST")
  @JSExportTopLevel("federationInboxHandler", "server")
  def inbox(c: HonoContextFacade): js.Promise[Response] =
    serve(c)(receive(c.request, _, PostingDependencies.runInBackground(c.executionCtx)))

  /**
    * WebFinger
    *
    * アカウント名かActor URIからActorを探します
    * resourceが無い -> 400
    * Actorが無い -> 404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> Actorの場所 | 失敗 -> エラー)
    */
  @route(".well-known/webfinger")
  @JSExportTopLevel("webfingerHandler", "server")
  def webfinger(c: HonoContextFacade): js.Promise[Response] = serve(c) { deps =>
    c.req.query("resource").toOption.fold(Future.successful(empty(400))) { resource =>
      val prefix = deps.site.actor("").stripSuffix("/")
      val username =
        if (resource.startsWith("acct:")) resource.drop(5).stripPrefix("@").split("@").toList match {
          case user :: host :: Nil if host.equalsIgnoreCase(deps.site.host) => Some(user)
          case _                                                            => None
        }
        else Option.when(resource.startsWith(prefix))(resource.stripPrefix(prefix).stripSuffix("/"))
      username.fold(Future.successful(missing)) { found =>
        FederationDocumentService.findProfile(deps.documents).run(found).map(_.fold(missing) { profile =>
          json(
            js.Dynamic.literal(
              subject = s"acct:${profile.username}@${deps.site.host}",
              aliases = js.Array(profile.id),
              links = js.Array(
                js.Dynamic.literal(rel = "self", `type` = "application/activity+json", href = profile.id),
                js.Dynamic.literal(rel = "http://webfinger.net/rel/profile-page", `type` = "text/html", href = profile.url)
              )
            ),
            "application/jrd+json; charset=utf-8"
          )
        })
      }
    }
  }

  /**
    * NodeInfoの場所
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> NodeInfoのURL | 失敗 -> エラー)
    */
  @route(".well-known/nodeinfo")
  @JSExportTopLevel("nodeInfoLinksHandler", "server")
  def nodeInfoLinks(c: HonoContextFacade): js.Promise[Response] = serve(c) { deps =>
    val link = js.Dynamic.literal(rel = s"$NodeInfoSchema/2.1", href = s"${deps.site.origin}/nodeinfo/2.1")
    Future.successful(json(js.Dynamic.literal(links = js.Array(link)), "application/json; charset=utf-8"))
  }

  /**
    * NodeInfo
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> NodeInfo | 失敗 -> エラー)
    */
  @route("nodeinfo/2.1")
  @JSExportTopLevel("nodeInfoHandler", "server")
  def nodeInfo(c: HonoContextFacade): js.Promise[Response] = serve(c) { _ =>
    Future.successful(json(
      js.Dynamic.literal(
        version = "2.1",
        software = js.Dynamic.literal(name = "3ch", version = "6", repository = "https://github.com/MontereyLangit/3ch"),
        protocols = js.Array("activitypub"),
        services = js.Dynamic.literal(inbound = js.Array[String](), outbound = js.Array[String]()),
        openRegistrations = true,
        usage = js.Dynamic.literal(users = js.Dynamic.literal()),
        metadata = js.Dynamic.literal()
      ),
      s"""application/json; profile="$NodeInfoSchema/2.1#"; charset=utf-8"""
    ))
  }

  /**
    * 予約したActivityの配送
    *
    * 失敗した配送は時間をおいて再試行する
    *
    * @param batch Queuesのメッセージ
    * @param env Workersの実行環境
    * @return Promise(配送の完了)
    */
  @JSExportTopLevel("deliverActivities", "server")
  def deliver(batch: QueueBatch, env: WorkerEnv): js.Promise[Unit] =
    FederationDependencies.from(env).fold(Future.unit) { deps =>
      Future.sequence(batch.messages.toVector.map(deliverMessage(deps, _))).map(_ => ())
    }.toJSPromise

  private val NodeInfoSchema = "http://nodeinfo.diaspora.software/ns/schema"

  private def deliverMessage(deps: FederationDependencies, message: QueueMessage): Future[Unit] = {
    val (activityId, inbox) = DeliveryRepository.readMessage(message.body)
    FederationDeliveryService.deliver(deps.delivery).run(FederationDeliveryService.Input(activityId, inbox, message.attempts))
      .recover { case NonFatal(_) =>
        logFailure("deliver")
        FederationDeliveryService.Outcome.Retry(60)
      }.map {
        case FederationDeliveryService.Outcome.Done         => message.ack()
        case FederationDeliveryService.Outcome.Retry(delay) => message.retry(js.Dynamic.literal(delaySeconds = delay))
      }
  }

  private def receive(request: Request, deps: FederationDependencies, runInBackground: Future[Unit] => Unit): Future[Response] = {
    val declared = Option(request.headers.get("content-length")).flatMap(_.toLongOption).getOrElse(0L)
    if (declared > MaxBodyLength) Future.successful(empty(413))
    else request.text().toFuture.flatMap { body =>
      if (new TextEncoder().encode(body).length > MaxBodyLength) Future.successful(empty(413))
      else JsonObject.parse(body).flatMap(ActivityDecoder.decodeActivity).fold(Future.successful(empty(400))) { activity =>
        val url = request.url
        val path = url.drop(new URL(url).origin.length)
        val signed = SignedRequest(request.method, path, name => Option(request.headers.get(name)), body)
        FederationSignatureService.authenticate(deps.signatures).run(signed).flatMap {
          // 削除済みのActorの鍵は取得できず、401では送り直しが続くので、受け付けたことにする
          case Left(SignatureRejection.KeyUnavailable) if isSelfDeletion(activity) => Future.successful(empty(202))
          case Left(rejection)                                                     =>
            js.Dynamic.global.console.warn(s"""{"event":"federation_rejected","reason":"${rejection.code}"}""")
            Future.successful(empty(401))
          case Right(signer) =>
            FederationInboxService.receive(deps.inbox(runInBackground)).run(FederationInboxService.Input(signer, activity, body)).map {
              case FederationInboxService.Result.Accepted  => empty(202)
              case FederationInboxService.Result.Forbidden => empty(403)
            }
        }
      }
    }
  }

  private def isSelfDeletion(activity: InboundActivity): Boolean = activity match {
    case InboundActivity.Delete(actor, target) => actor == target
    case _                                     => false
  }

  private def countRelations(c: HonoContextFacade, relation: Relation): js.Promise[Response] = serve(c) { deps =>
    FederationDocumentService.countRelations(deps.documents).run((name(c), relation)).map(_.fold(missing) { total =>
      val id = deps.site.origin + new URL(c.request.url).pathname
      Responses.response(ActivityEncoder.encodeCollection(id, total), 200, headers(ActivityJson))
    })
  }

  private def name(c: HonoContextFacade): String = c.req.param("name").getOrElse("")

  /** 例外の内容を応答とログに出さず、503にする */
  private def serve(c: HonoContextFacade)(f: FederationDependencies => Future[Response]): js.Promise[Response] =
    Future.unit.flatMap(_ => FederationDependencies.from(c.env).fold(Future.successful(missing))(f)).recover { case NonFatal(_) =>
      logFailure("request")
      empty(503)
    }.toJSPromise

  private def logFailure(operation: String): Unit = {
    js.Dynamic.global.console.error(s"""{"event":"federation_failed","operation":"$operation"}""")
    ()
  }

  private def json(body: js.Object, contentType: String): Response =
    Responses.response(js.JSON.stringify(body), 200, headers(contentType) ++= Seq("Access-Control-Allow-Origin" -> "*"))

  private def headers(contentType: String): js.Dictionary[String] = js.Dictionary("Content-Type" -> contentType)

  private def missing: Response = empty(404)

  private def empty(status: Int): Response = Responses.response(null, status)
}
