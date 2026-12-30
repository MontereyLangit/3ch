package io._3ch.bbs.repository.impl

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.bbs.external.sql.SqlRow
import EntityRows.given
import io._3ch.common.domain.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** BoardV2DurableObject を、Worker 側のリポジトリ（スレッド一覧・フィード・スレ立て履歴）から node:sqlite 上で確かめる */
class BoardDoRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get
  private def key(n: Int): ThreadKey = ThreadKey.create(T / 1000 + n).toOption.get

  private def title(text: String): ThreadTitle = ThreadTitle.create(text).toOption.get
  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  private def thread(n: Int, resnum: Int, postedAt: Long): Thread =
    Thread(news, key(n), title(s"題名$n"), None, resnum, 0, 0, ThreadStatus.Active, postedAt)

  private def feedPost(board: BoardId, n: Int, resNo: Int, createdAt: Long): FeedPost = FeedPost(
    board,
    key(n),
    resNo,
    "774",
    "",
    "",
    "ID:a",
    s"本文$resNo",
    Option.when(resNo == 1)(title(s"題名$n")),
    Option.when(resNo == 1)(0),
    Option.when(resNo == 1)(0),
    createdAt
  )

  test("スレッド一覧はBBS D1から一度だけ読み、以後の変更をメモリ上で反映する") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- BoardRepository.insert(env.worker)(Board(news, "ニュース", settings(""), "", None, 0, T, T))
      _ <- ThreadRepository.insert(env.worker)(thread(1, 1, T), settings(""))
      _ <- ThreadRepository.insert(env.worker)(thread(2, 1, T + 1), settings(""))
      loaded <- ThreadRepository.findList(env.worker)(news)
      _ <- ThreadRepository.updateList(env.worker)(thread(1, 2, T + 2))
      bumped <- ThreadRepository.findList(env.worker)(news)
      _ <- ThreadRepository.reloadList(env.worker)(news)
      reloaded <- ThreadRepository.findList(env.worker)(news)
    } yield {
      assertEquals(loaded.map(_.threadKey), Vector(key(2), key(1)))
      assertEquals(bumped, Vector(thread(1, 2, T + 2), thread(2, 1, T + 1)))
      assertEquals(reloaded, loaded)
    }
  }

  test("一覧は最終書き込みの新しい順に並べ替え、古い内容を無視し、削除したスレッドを除く") {
    val env = new SqliteTestKit.Env()
    val update = ThreadRepository.updateList(env.worker)
    val find = ThreadRepository.findList(env.worker)
    for {
      _ <- find(news)
      _ <- update(thread(1, 5, T + 1))
      _ <- update(thread(2, 1, T + 2))
      _ <- update(thread(1, 4, T + 9))
      stale <- find(news)
      _ <- update(thread(1, 6, T + 3))
      bumped <- find(news)
      _ <- update(thread(2, 1, T + 2).copy(status = ThreadStatus.Deleted))
      rest <- find(news)
    } yield {
      assertEquals(stale, Vector(thread(2, 1, T + 2), thread(1, 5, T + 1)))
      assertEquals(bumped, Vector(thread(1, 6, T + 3), thread(2, 1, T + 2)))
      assertEquals(rest, Vector(thread(1, 6, T + 3)))
    }
  }

  test("一覧は渡した上限を超えた古いスレッドを除く") {
    val env = new SqliteTestKit.Env()
    val stub = env.worker.BOARD_DO.get(env.worker.BOARD_DO.idFromName("news"))
    for {
      _ <- ThreadRepository.findList(env.worker)(news)
      _ <- stub.putThread(SqlRow[Thread].encode(thread(1, 1, T)), 2).toFuture
      _ <- stub.putThread(SqlRow[Thread].encode(thread(2, 1, T + 1)), 2).toFuture
      _ <- stub.putThread(SqlRow[Thread].encode(thread(3, 1, T + 2)), 2).toFuture
      threads <- ThreadRepository.findList(env.worker)(news)
    } yield assertEquals(threads.map(_.threadKey), Vector(key(3), key(2)))
  }

  test("一覧の読み込み中に変更があれば、読んだ古い内容をキャッシュしない") {
    val env = new SqliteTestKit.Env()
    val stub = env.worker.BOARD_DO.get(env.worker.BOARD_DO.idFromName("news"))
    for {
      _ <- BoardRepository.insert(env.worker)(Board(news, "ニュース", settings(""), "", None, 0, T, T))
      before <- stub.getThreads().toFuture
      _ <- ThreadRepository.insert(env.worker)(thread(1, 1, T), settings(""))
      _ <- ThreadRepository.updateList(env.worker)(thread(1, 1, T))
      _ <- stub.cacheThreads(js.Array(), before.revision).toFuture
      cached <- stub.getThreads().toFuture
      threads <- ThreadRepository.findList(env.worker)(news)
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
    env.bbs.exec("ALTER TABLE threads RENAME TO hidden")
    for {
      _ <- ThreadRepository.findList(env.worker)(news).failed
      _ = env.bbs.exec("ALTER TABLE hidden RENAME TO threads")
      threads <- ThreadRepository.findList(env.worker)(news)
    } yield assertEquals(threads, Vector.empty)
  }

  test("フィードはスレッドごとに>>1と最新3件を残し、更新の新しい順に返す") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- FeedRepository.putPosts(env.worker)(None, (1 to 6).map(n => feedPost(news, 1, n, T + n)).toVector)
      _ <- FeedRepository.putPosts(env.worker)(None, Vector(feedPost(live, 1, 1, T + 100)))
      threads <- FeedRepository.findThreads(env.worker)(None, 10, 0)
      second <- FeedRepository.findThreads(env.worker)(None, 1, 1)
      newPosts <- FeedRepository.findNewPosts(env.worker)(None, 2)
      _ <- FeedRepository.updateCounts(env.worker)(None, live, key(1), 7, 2)
      counted <- FeedRepository.findThreads(env.worker)(None, 1, 0)
      _ <- FeedRepository.deleteThread(env.worker)(None, news, key(1))
      rest <- FeedRepository.findThreads(env.worker)(None, 10, 0)
      own <- FeedRepository.findThreads(env.worker)(Some(news), 10, 0)
    } yield {
      assertEquals(threads.map(p => (p.boardId, p.resNo)), Vector((live, 1), (news, 1), (news, 4), (news, 5), (news, 6)))
      assertEquals(second.map(_.resNo), Vector(1, 4, 5, 6))
      assertEquals(newPosts.map(p => (p.boardId, p.threadSubject, p.resNo)), Vector((live, title("題名1"), 1), (news, title("題名1"), 6)))
      assertEquals(counted.map(p => (p.pv, p.ccu)), Vector((Some(7), Some(2))))
      assertEquals(rest.map(_.boardId), Vector(live))
      assertEquals(own, Vector.empty, "総合フィードと板のフィードは別のDOに持つ")
    }
  }

  test("フィードは500スレッドを超えると更新の古いものから消す") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- FeedRepository.putPosts(env.worker)(None, (1 to 501).map(n => feedPost(news, n, 1, T + n)).toVector)
      threads <- FeedRepository.findThreads(env.worker)(None, 1000, 0)
    } yield {
      assertEquals(threads.length, 500)
      assertEquals(threads.lastOption.map(_.threadKey), Some(key(2)))
    }
  }

  test("スレ立ては直近の件数だけを見て、不明な項目は一致させない") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- ThreadRepository.addTatesugi(env.worker)(news, ThreadTatesugi(Some(4294967295L), Some("13"), Some("dev"), T))
      _ <- ThreadRepository.addTatesugi(env.worker)(news, ThreadTatesugi(None, Some("27"), None, T + 1))
      same <- ThreadRepository.findTatesugi(env.worker)(news, 2, Some(4294967295L), Some("13"), None)
      mixed <- ThreadRepository.findTatesugi(env.worker)(news, 2, Some(4294967295L), Some("27"), None)
      passed <- ThreadRepository.findTatesugi(env.worker)(news, 1, Some(4294967295L), Some("13"), Some("dev"))
      unknown <- ThreadRepository.findTatesugi(env.worker)(news, 2, None, None, None)
    } yield {
      assertEquals(same, ThreadTatesugiMatch(byIspRange = true, byAsn = true, byRegion = true, byDevice = false))
      assertEquals(mixed, ThreadTatesugiMatch(byIspRange = false, byAsn = true, byRegion = true, byDevice = false))
      val none = ThreadTatesugiMatch(byIspRange = false, byAsn = false, byRegion = false, byDevice = false)
      assertEquals((passed, unknown), (none, none))
    }
  }
}
