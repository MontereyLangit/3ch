package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.web.{HttpClient, HttpReply}
import io._3ch.ch3.common.model.JsonObject
import io._3ch.ch3.model.federation.{RemoteActor, RemoteObject}
import io._3ch.ch3.util.{ActivityDecoder, HttpSigner}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 外部サーバの署名に使う鍵
  *
  * @param id 鍵URI
  * @param privateKey 秘密鍵（PKCS#8のbase64）
  */
final case class SigningKey(id: String, privateKey: String) {

  /**
    * 秘密鍵を含まない文字列にします
    *
    * @return 伏せ字にした文字列
    */
  override def toString: String = s"SigningKey($id, ***)"
}

/**
  * 外部サーバのActivityPubの文書のリポジトリ
  *
  * 通信してよいURLかは呼び出し側で確かめること
  */
object RemoteDocumentRepository {

  /** 応答の本文の最大のバイト数 */
  private val MaxLength = 1048576

  private val MediaType = """application/ld+json; profile="https://www.w3.org/ns/activitystreams""""

  /**
    * Actorを取得します
    *
    * 鍵だけの文書を返すサーバでは、鍵の持ち主を取得する
    *
    * @param key 署名に使う鍵（無ければ署名しない）
    * @param uri Actor URIか鍵URI
    * @return Actor
    */
  def fetchActor(key: () => Future[Option[SigningKey]])(uri: String): Future[Option[RemoteActor]] = {
    val url = uri.takeWhile(_ != '#')
    fetchDocument(key, url).flatMap(_.fold(Future.successful(Option.empty[RemoteActor])) { json =>
      ActivityDecoder.decodeActor(json) match {
        case Some(actor) => Future.successful(Some(actor).filter(found => found.id == url || found.keyId == uri))
        case None        =>
          json.text("owner").filter(_ != url).fold(Future.successful(Option.empty[RemoteActor])) { owner =>
            fetchDocument(key, owner).map(_.flatMap(ActivityDecoder.decodeActor).filter(found => found.id == owner && found.keyId == uri))
          }
      }
    })
  }

  /**
    * 投稿を取得します
    *
    * @param key 署名に使う鍵（無ければ署名しない）
    * @param id Object ID
    * @return 投稿（別の投稿を返した場合はNone）
    */
  def fetchObject(key: () => Future[Option[SigningKey]])(id: String): Future[Option[RemoteObject]] =
    fetchDocument(key, id).map(_.flatMap(ActivityDecoder.decodeObject).filter(_.id == id))

  /**
    * 投稿が削除されたかを調べます
    *
    * 応答が無いときなど、削除されたと言い切れなければfalse
    *
    * @param key 署名に使う鍵（無ければ署名しない）
    * @param id Object ID
    * @return 削除されたか
    */
  def isGone(key: () => Future[Option[SigningKey]])(id: String): Future[Boolean] = fetch(key, id).map(_.exists { reply =>
    reply.status == 404 || reply.status == 410 ||
    (reply.status == 200 && JsonObject.parse(reply.body).flatMap(_.text("type")).contains("Tombstone"))
  })

  /**
    * アカウント名からActor URIを取得します（WebFinger）
    *
    * @param username ユーザー名
    * @param host ホスト名
    * @return Actor URI
    */
  def fetchActorId(username: String, host: String): Future[Option[String]] = {
    val resource = js.URIUtils.encodeURIComponent(s"acct:$username@$host")
    HttpClient.exchange(
      "GET",
      s"https://$host/.well-known/webfinger?resource=$resource",
      Seq("Accept" -> "application/jrd+json, application/json", "User-Agent" -> UserAgent),
      None,
      MaxLength
    ).map(_.filter(_.status == 200).flatMap(reply => JsonObject.parse(reply.body)).flatMap { json =>
      json.children("links").find { link =>
        link.text("rel").contains("self") && link.text("type").exists(kind => kind == "application/activity+json" || kind == MediaType)
      }.flatMap(_.text("href"))
    })
  }

  /**
    * 署名したActivityをinboxに送ります
    *
    * @param key 署名に使う鍵
    * @param inbox inboxのURL
    * @param json ActivityのJSON
    * @return 応答の状態コード（応答が無ければNone）
    */
  def submitActivity(key: SigningKey)(inbox: String, json: String): Future[Option[Int]] = {
    val (host, path) = target(inbox)
    for {
      signed <- HttpSigner.signedHeaders(key.id, key.privateKey, "POST", host, path, Some(json))
      reply <- HttpClient.exchange(
        "POST",
        inbox,
        signed ++ Seq("Content-Type" -> "application/activity+json", "Accept" -> "application/activity+json", "User-Agent" -> UserAgent),
        Some(json),
        MaxLength
      )
    } yield reply.map(_.status)
  }

  private val UserAgent = "3ch"

  private def fetchDocument(key: () => Future[Option[SigningKey]], url: String): Future[Option[JsonObject]] =
    fetch(key, url).map(_.filter(_.status == 200).flatMap(reply => JsonObject.parse(reply.body)))

  /** 署名が無いと応答しないサーバ（Mastodonのsecure modeなど）があるので、鍵があれば署名する */
  private def fetch(key: () => Future[Option[SigningKey]], url: String): Future[Option[HttpReply]] = {
    val (host, path) = target(url)
    for {
      found <- key()
      signed <- found.fold(Future.successful(Seq.empty[(String, String)])) { signing =>
        HttpSigner.signedHeaders(signing.id, signing.privateKey, "GET", host, path, None)
      }
      reply <- HttpClient.exchange(
        "GET",
        url,
        signed ++ Seq("Accept" -> s"application/activity+json, $MediaType", "User-Agent" -> UserAgent),
        None,
        MaxLength
      )
    } yield reply
  }

  /** URLから、署名に使うホスト名と、クエリを含むパスを取り出す */
  private def target(url: String): (String, String) = {
    val rest = url.stripPrefix("https://").takeWhile(_ != '#')
    val (host, path) = rest.span(char => char != '/' && char != '?')
    (host.toLowerCase, if (path.startsWith("/")) path else s"/$path")
  }
}
