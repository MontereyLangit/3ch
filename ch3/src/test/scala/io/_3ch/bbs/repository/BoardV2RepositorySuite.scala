package io._3ch.bbs.repository

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.bbs.repository.d1.{BoardCatalogRepository, ThreadCatalogRepository}
import io._3ch.bbs.repository.d1.D1Sql
import io._3ch.common.domain.{BoardId, ThreadKey}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** BoardV2DurableObject を、Worker 側のリポジトリから node:sqlite 上で確かめる */
class BoardV2RepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get
  private def key(n: Int): ThreadKey = ThreadKey.create(T / 1000 + n).toOption.get

  private def thread(n: Int, resnum: Int, postedAt: Long): Thread =
    Thread(news, key(n), s"題名$n", None, resnum, 0, 0, ThreadStatus.Active, postedAt)

  private def feedPost(board: BoardId, n: Int, resNo: Int, createdAt: Long): FeedPost = FeedPost(
    board,
    key(n),
    resNo,
    "774",
    "",
    "",
    "ID:a",
    s"本文$resNo",
    Option.when(resNo == 1)(s"題名$n"),
    Option.when(resNo == 1)(0),
    Option.when(resNo == 1)(0),
    createdAt
  )

  test("スレッド一覧はBBS D1から一度だけ読み、以後の変更をメモリ上で反映する") {
    val env = new SqliteTestKit.Env()
    val sql = new D1Sql(env.worker.BBS_DB)
    val catalog = new ThreadCatalogRepository(sql)
    val board = new BoardV2Repository(news, env.worker)
    for {
      _ <- new BoardCatalogRepository(sql).insert(Board(news, "ニュース", "", "", None, 0, T, T))
      _ <- catalog.insert(thread(1, 1, T), "")
      _ <- catalog.insert(thread(2, 1, T + 1), "")
      loaded <- board.findThreads()
      _ <- board.putThread(thread(1, 2, T + 2))
      bumped <- board.findThreads()
      _ <- board.reloadThreads()
      reloaded <- board.findThreads()
    } yield {
      assertEquals(loaded.map(_.threadKey), Vector(key(2), key(1)))
      assertEquals(bumped, Vector(thread(1, 2, T + 2), thread(2, 1, T + 1)))
      assertEquals(reloaded, loaded)
    }
  }

  test("一覧の読み込み中に変更があれば、読んだ古い内容をキャッシュしない") {
    val env = new SqliteTestKit.Env()
    val sql = new D1Sql(env.worker.BBS_DB)
    val catalog = new ThreadCatalogRepository(sql)
    val stub = env.worker.BOARD_DO.get(env.worker.BOARD_DO.idFromName("news"))
    val board = new BoardV2Repository(news, env.worker)
    for {
      _ <- new BoardCatalogRepository(sql).insert(Board(news, "ニュース", "", "", None, 0, T, T))
      before <- stub.getThreads().toFuture
      _ <- catalog.insert(thread(1, 1, T), "")
      _ <- board.putThread(thread(1, 1, T))
      _ <- stub.cacheThreads(js.Array(), before.revision).toFuture
      cached <- stub.getThreads().toFuture
      threads <- board.findThreads()
      reused <- stub.getThreads().toFuture
    } yield {
      assert(before.threads.isEmpty)
      assert(cached.threads.isEmpty)
      assertEquals(threads, Vector(thread(1, 1, T)))
      assertEquals(reused.threads.map(_.length), 1: js.UndefOr[Int])
    }
  }

  test("一覧の読み込みに失敗しても、次の呼び出しで読み直す") {
    val env = new SqliteTestKit.Env()
    val board = new BoardV2Repository(news, env.worker)
    env.bbs.exec("ALTER TABLE threads RENAME TO hidden")
    for {
      _ <- board.findThreads().failed
      _ = env.bbs.exec("ALTER TABLE hidden RENAME TO threads")
      threads <- board.findThreads()
    } yield assertEquals(threads, Vector.empty)
  }

  test("フィードはスレッドごとに>>1と最新3件を残し、更新の新しい順に返す") {
    val env = new SqliteTestKit.Env()
    val feed = BoardV2Repository.topFeed(env.worker)
    for {
      _ <- feed.putPosts((1 to 6).map(n => feedPost(news, 1, n, T + n)).toVector)
      _ <- feed.putPosts(Vector(feedPost(live, 1, 1, T + 100)))
      threads <- feed.findThreads(10, 0)
      second <- feed.findThreads(1, 1)
      newPosts <- feed.findNewPosts(2)
      _ <- feed.updateCounts(live, key(1), 7, 2)
      counted <- feed.findThreads(1, 0)
      _ <- feed.deleteThread(news, key(1))
      rest <- feed.findThreads(10, 0)
      own <- new BoardV2Repository(news, env.worker).feed.findThreads(10, 0)
    } yield {
      assertEquals(threads.map(p => (p.boardId, p.resNo)), Vector((live, 1), (news, 1), (news, 4), (news, 5), (news, 6)))
      assertEquals(second.map(_.resNo), Vector(1, 4, 5, 6))
      assertEquals(newPosts.map(p => (p.boardId, p.threadSubject, p.resNo)), Vector((live, "題名1", 1), (news, "題名1", 6)))
      assertEquals(counted.map(p => (p.pv, p.ccu)), Vector((Some(7), Some(2))))
      assertEquals(rest.map(_.boardId), Vector(live))
      assertEquals(own, Vector.empty, "総合フィードと板のフィードは別のDOに持つ")
    }
  }

  test("フィードは500スレッドを超えると更新の古いものから消す") {
    val feed = BoardV2Repository.topFeed(new SqliteTestKit.Env().worker)
    for {
      _ <- feed.putPosts((1 to 501).map(n => feedPost(news, n, 1, T + n)).toVector)
      threads <- feed.findThreads(1000, 0)
    } yield {
      assertEquals(threads.length, 500)
      assertEquals(threads.lastOption.map(_.threadKey), Some(key(2)))
    }
  }

  test("スレ立ては直近の件数だけを見て、不明な項目は一致させない") {
    val board = new BoardV2Repository(news, new SqliteTestKit.Env().worker)
    for {
      _ <- board.addThreadTatesugi(ThreadTatesugi(Some(4294967295L), Some("13"), Some("dev"), T))
      _ <- board.addThreadTatesugi(ThreadTatesugi(None, Some("27"), None, T + 1))
      same <- board.findThreadTatesugi(2, Some(4294967295L), Some("13"), None)
      mixed <- board.findThreadTatesugi(2, Some(4294967295L), Some("27"), None)
      passed <- board.findThreadTatesugi(1, Some(4294967295L), Some("13"), Some("dev"))
      unknown <- board.findThreadTatesugi(2, None, None, None)
    } yield {
      assertEquals(same, ThreadTatesugiMatch(byIspRange = true, byAsn = true, byRegion = true, byDevice = false))
      assertEquals(mixed, ThreadTatesugiMatch(byIspRange = false, byAsn = true, byRegion = true, byDevice = false))
      val none = ThreadTatesugiMatch(byIspRange = false, byAsn = false, byRegion = false, byDevice = false)
      assertEquals((passed, unknown), (none, none))
    }
  }
}
