package io._3ch.ch3.repository.impl

import io._3ch.ch3.`do`.SqliteTestKit
import io._3ch.ch3.model.entity.{ActorType, FederatedObject}
import io._3ch.ch3.model.federation.FederationTestKit.*
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class FederatedObjectRepositorySuite extends munit.FunSuite {
  private val alice = remoteActor("alice")
  private val moved = BoardId.create("moved").toOption.get
  private val nextKey = ThreadKey.create(key.value + 1).toOption.get

  private def claimed(id: String, at: Long = T) = FederatedObject(id, alice.id, news, key, None, None, at, None)

  test("書き込み権は1度だけ確保でき、解放するか時間がたつと確保し直せる") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val objects = FederatedObjectRepository
    for {
      _ <- ActorRepository.upsertExternal(env)(alice)
      first <- objects.claim(env)(claimed("a"), T - 60000)
      again <- objects.claim(env)(claimed("a", T + 1), T - 59999)
      stale <- objects.claim(env)(claimed("a", T + 70000), T + 10000)
      _ <- objects.release(env)("a")
      released <- objects.claim(env)(claimed("a"), T - 60000)
      _ <- objects.complete(env)("a", nextKey, 1)
      done <- objects.claim(env)(claimed("a", T + 900000), T + 800000)
      _ <- objects.release(env)("a")
      found <- objects.findByPost(env)(news, nextKey, 1)
    } yield {
      val any = Some(claimed("a"))
      assertEquals((first, again, stale, released, done), (any, None, Some(claimed("a", T + 70000)), any, None))
      assertEquals(found, Some(claimed("a").copy(threadKey = nextKey, resNo = Some(1))))
    }
  }

  test("奪った確保と、書き込めたか分からない投稿の確保は、最初の書き込み先を引き継ぐ") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val objects = FederatedObjectRepository
    def elsewhere(at: Long) = claimed("a", at).copy(boardId = moved, threadKey = nextKey)
    for {
      _ <- ActorRepository.upsertExternal(env)(alice)
      _ <- objects.claim(env)(claimed("a"), T - 60000)
      stale <- objects.claim(env)(elsewhere(T + 70000), T + 10000)
      _ <- objects.suspend(env)("a")
      resumed <- objects.claim(env)(elsewhere(T + 70001), T + 10001)
      _ <- objects.complete(env)("a", key, 1)
      _ <- objects.suspend(env)("a")
      found <- objects.find(env)("a")
    } yield {
      assertEquals((stale, resumed), (Some(claimed("a", T + 70000)), Some(claimed("a", T + 70001))))
      assertEquals(found.map(_.createdAt), Some(T + 70001))
    }
  }

  test("板とActorごとの一覧と件数は、削除済みを除き、板では外部の投稿で始まったスレッドを除く") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val objects = FederatedObjectRepository
    val nick = localActor("nick", ActorType.Public, account = Some("acc"))
    def post(id: String, author: String, no: Int) = FederatedObject(id, author, news, key, Some(no), None, T + no, None)
    for {
      _ <- ActorRepository.upsertExternal(env)(alice)
      _ <- ActorRepository.insert(env)(nick)
      _ <- objects.insert(env)(post("t", nick.id, 1))
      _ <- objects.insert(env)(post("r", nick.id, 2))
      _ <- objects.insert(env)(post("x", alice.id, 1).copy(threadKey = nextKey))
      threads <- objects.listThreads(env)(news, 10)
      count <- objects.countThreads(env)(news)
      recent <- objects.countByActor(env)(nick.id, T + 2, false)
      opened <- objects.countByActor(env)(nick.id, T, true)
      _ <- objects.updateThreadPlace(env)((news, key), (moved, nextKey))
      place <- objects.find(env)("r")
      deleted <- objects.updateDeleted(env)("t", T + 5)
      again <- objects.updateDeleted(env)("t", T + 6)
      own <- objects.listByActor(env)(nick.id, 10)
      total <- objects.countObjects(env)(nick.id)
      _ <- objects.updateThreadDeleted(env)(moved, nextKey, T + 7)
      left <- objects.countObjects(env)(nick.id)
    } yield {
      assertEquals((threads.map(_.id), count, recent, opened), (Vector("t"), 1, 1, 1))
      assertEquals(place.map(found => (found.boardId, found.threadKey)), Some((moved, nextKey)))
      assertEquals((deleted, again, own.map(_.id), total, left), (true, false, Vector("r"), 1, 0))
    }
  }
}
