package io._3ch.ch3.service.federation

import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.`do`.{DurableTestKit, SqliteTestKit}
import io._3ch.ch3.model.entity.{Post, ThreadStatus}
import io._3ch.ch3.model.federation.*
import io._3ch.ch3.model.federation.FederationTestKit.*
import io._3ch.ch3.model.posting.moderation.ModerationDecision
import io._3ch.ch3.model.posting.{ThreadPosting, ThreadWriteResult}
import io._3ch.ch3.repository.impl.{ActorRepository, FederatedObjectRepository, PostRepository, ThreadRepository}
import io._3ch.ch3.service.posting.{ReplyThreadService, ThreadWriteService}
import io._3ch.ch3.common.model.{BbsSettings, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** 途中で失敗した外部の投稿が届き直しても1度だけ書き込むことを、DO と D1 をつないで確かめる */
class FederationImportRedeliverySuite extends munit.FunSuite {
  import FederationImportService.Outcome

  private val alice = remoteActor("alice")
  private val thread = note(alice, "https://remote.example/1", "<p>本文</p>", Some("題名"))
  private val reply = note(alice, "https://remote.example/2", "<p>返信</p>", inReplyTo = Some(thread.id))
  private def failed[A]: Future[A] = Future.failed(new IllegalStateException("応答なし"))

  private final class Server {
    val env: DurableTestKit.Env = DurableTestKit.newEnv()
    private val objects = SqliteTestKit.databaseEnv("activitypub")
    private val threads = ReplyThreadService.find(ServiceDependencies.replyThread(env.worker))
    private val write = ThreadWriteService.write(ServiceDependencies.threadWrite(env.worker, _ => ()))
    var now: Long = T
    var isDatabaseDown = false
    var losesResponse = false

    private def reachable[A](result: => Future[A]): Future[A] = if (isDatabaseDown) failed else result

    private val deps = FederationImportService.Dependencies(
      actors = RemoteActorService.Dependencies(
        site,
        id => Future.successful(Vector(alice, group).find(_.id == id)),
        _ => Future.successful(None),
        (_, _) => Future.successful(false),
        () => now
      ),
      fetchObject = _ => Future.successful(None),
      findObject = FederatedObjectRepository.find(objects),
      claimObject = FederatedObjectRepository.claim(objects),
      completeObject = (id, key, number) => reachable(FederatedObjectRepository.complete(objects)(id, key, number)),
      releaseObject = id => reachable(FederatedObjectRepository.release(objects)(id)),
      suspendObject = id => reachable(FederatedObjectRepository.suspend(objects)(id)),
      countByActor = FederatedObjectRepository.countByActor(objects),
      listFollowerBoards = _ => Future.successful(Vector.empty),
      isBlocked = (_, _) => Future.successful(false),
      hasCap = _ => Future.successful(false),
      boardSettings = _ => Future.successful(BbsSettings.create("", news)),
      findThread = (board, key) => threads.run((board, key)),
      writeThread = (posting: ThreadPosting) =>
        write.run(posting).flatMap(result => if (losesResponse) failed[ThreadWriteResult] else Future.successful(result)),
      replacePost = (_, _, _) => Future.successful(false),
      checkModeration = input => Future.successful(ModerationDecision.Pass(input.form)),
      datDate = _ => "日付"
    )

    def prepare(): Future[Unit] = ActorRepository.upsertExternal(objects)(alice).map(_ => ())

    def deliver(post: RemoteObject): Future[Outcome] =
      FederationImportService.importPost(deps).run(
        FederationImportService.Input(alice, ObjectReference(post.id, Some(post)), isShared = false)
      )

    def listKeys(): Future[Vector[ThreadKey]] = ThreadRepository.listKeys(env.worker)(news, ThreadStatus.Active)

    def posts(): Future[Vector[Post]] =
      listKeys().flatMap(keys => Future.sequence(keys.map(PostRepository.listPosts(env.worker)(news, _)))).map(_.flatten)
  }

  private def place(outcome: Outcome): Option[(Long, Option[Int])] = outcome match {
    case Outcome.Written(stored, _) => Some((stored.threadKey.value, stored.resNo))
    case _                          => None
  }

  Seq(("すぐに", 1000L), ("確保の期限が切れた後に", 70000L)).foreach { (label, delay) =>
    test(s"レスの記録に失敗したスレ立てと返信は、$label 届き直しても1度だけ書き込む") {
      val server = Server()
      for {
        _ <- server.prepare()
        _ = server.losesResponse = true
        _ <- server.deliver(thread).failed
        _ = { server.losesResponse = false; server.now += delay }
        opened <- server.deliver(thread)
        _ = server.losesResponse = true
        _ <- server.deliver(reply).failed
        _ = { server.losesResponse = false; server.now += delay }
        replied <- server.deliver(reply)
        again <- server.deliver(reply)
        posts <- server.posts()
      } yield {
        assertEquals(place(opened), Some((key.value, Some(1))))
        assertEquals(place(replied), Some((key.value, Some(2))))
        assertEquals(again, Outcome.Ignored)
        assertEquals(posts.map(_.objectId), Vector(Some(thread.id), Some(reply.id)))
      }
    }
  }

  test("確保の期限が切れるまでD1が止まり、レスの記録も書き込み権の解放もできなくても、1度だけ書き込む") {
    val server = Server()
    for {
      _ <- server.prepare()
      _ = server.isDatabaseDown = true
      _ <- server.deliver(thread).failed
      _ = { server.isDatabaseDown = false; server.now += 30000 }
      early <- server.deliver(thread)
      _ = server.now += 40000
      late <- server.deliver(thread)
      posts <- server.posts()
    } yield {
      assertEquals(early, Outcome.Ignored)
      assertEquals(place(late), Some((key.value, Some(1))))
      assertEquals(posts.length, 1)
    }
  }

  test("スレッドキーをずらして書き込んだスレ立ても、一覧への登録の失敗も、届き直したら同じスレッドで完了する") {
    val server = Server()
    val other = thread.copy(id = "https://remote.example/other", title = Some("別の題名"))
    for {
      _ <- server.prepare()
      _ <- server.deliver(other)
      _ = server.env.failSql("INSERT INTO threads", "D1 write failed")
      _ <- server.deliver(thread).failed
      _ = { server.env.restore(); server.now += 5000 }
      opened <- server.deliver(thread)
      keys <- server.listKeys()
      posts <- server.posts()
    } yield {
      assertEquals(place(opened), Some((key.value + 1, Some(1))))
      assertEquals(keys.map(_.value).sorted, Vector(key.value, key.value + 1))
      assertEquals(posts.flatMap(_.objectId).sorted, Vector(thread.id, other.id))
    }
  }

  test("記録の前に削除されたスレッドは、届き直しても立て直さない") {
    val server = Server()
    for {
      _ <- server.prepare()
      _ = server.losesResponse = true
      _ <- server.deliver(thread).failed
      _ <- ThreadRepository.updateStatus(server.env.worker)(news, key, ThreadStatus.Deleted)
      _ <- PostRepository.updateStatus(server.env.worker)(news, key, ThreadStatus.Deleted)
      _ = { server.losesResponse = false; server.now += 70000 }
      _ <- server.deliver(thread)
      keys <- server.listKeys()
    } yield assertEquals(keys, Vector.empty)
  }
}
