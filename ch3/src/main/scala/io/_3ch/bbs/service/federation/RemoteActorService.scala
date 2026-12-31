package io._3ch.bbs.service.federation

import cats.data.Kleisli
import io._3ch.bbs.model.entity.{Actor, ActorType}
import io._3ch.bbs.model.federation.{FederationSite, RemoteActor, RemoteUrl}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 外部Actorの取得サービス
  */
object RemoteActorService {

  /** 保存した外部Actorを取得し直すまでの時間（ミリ秒） */
  private val Lifetime = 86400000L

  /**
    * 依存関係
    *
    * @param site このサイト
    * @param findActor 保存したActorの取得
    * @param fetchActor 外部サーバからのActorの取得（Actor URIか鍵URI）
    * @param saveActor 外部Actorと公開鍵の保存
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      site: FederationSite,
      findActor: String => Future[Option[Actor]],
      fetchActor: String => Future[Option[RemoteActor]],
      saveActor: (RemoteActor, Long) => Future[Boolean],
      nowMillis: () => Long
  )

  /**
    * Actorを取得します
    *
    * 保存していないか古い外部Actorは取得し直し、失敗したら保存済みのものを使う
    *
    * @param deps 依存関係
    * @return Actor URIからActorへのKleisli射
    */
  def resolve(deps: Dependencies): Kleisli[Future, String, Option[Actor]] = Kleisli { id =>
    deps.findActor(id).flatMap {
      case Some(actor) if actor.`type` != ActorType.External || actor.fetchedAt.exists(_ > deps.nowMillis() - Lifetime) =>
        Future.successful(Some(actor))
      case stale => refresh(deps).run(id).map(_.orElse(stale))
    }
  }

  /**
    * 外部Actorを取得し直して保存します
    *
    * 別のサーバのActorを名乗る応答は保存しない
    *
    * @param deps 依存関係
    * @return Actor URIか鍵URIから、保存したActorへのKleisli射
    */
  def refresh(deps: Dependencies): Kleisli[Future, String, Option[Actor]] = Kleisli { uri =>
    if (!RemoteUrl.isFetchable(uri, deps.site)) Future.successful(None)
    else deps.fetchActor(uri).flatMap {
      case Some(remote) if isConsistent(uri, remote) =>
        val now = deps.nowMillis()
        deps.saveActor(remote, now).map(saved => Option.when(saved)(remote.toActor(now)))
      case _ => Future.successful(None)
    }
  }

  private def isConsistent(uri: String, remote: RemoteActor): Boolean =
    (Vector(remote.id, remote.keyId, remote.inbox) ++ remote.sharedInbox).forall(RemoteUrl.sameHost(uri, _))
}
