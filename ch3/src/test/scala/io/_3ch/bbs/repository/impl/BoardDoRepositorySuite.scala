package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.entity.*
import io._3ch.bbs.`do`.SqliteTestKit
import io._3ch.bbs.external.sql.SqlRow
import EntityRows.given
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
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
      loaded <- ThreadRepository.list(env.worker)(news)
      _ <- ThreadRepository.updateList(env.worker)(thread(1, 2, T + 2))
      bumped <- ThreadRepository.list(env.worker)(news)
      _ <- ThreadRepository.reloadList(env.worker)(news)
      reloaded <- ThreadRepository.list(env.worker)(news)
    } yield {
      assertEquals(loaded.map(_.threadKey), Vector(key(2), key(1)))
      assertEquals(bumped, Vector(thread(1, 2, T + 2), thread(2, 1, T + 1)))
      assertEquals(reloaded, loaded)
    }
  }

  /** 板と、レス数1のスレッド1・2をBBS D1に入れる */
  private def withThreads(env: SqliteTestKit.Env): Future[Unit] = for {
    _ <- BoardRepository.insert(env.worker)(Board(news, "ニュース", settings(""), "", None, 0, T, T))
    _ <- ThreadRepository.insert(env.worker)(thread(1, 1, T), settings(""))
    _ <- ThreadRepository.insert(env.worker)(thread(2, 1, T + 1), settings(""))
  } yield ()

  test("一覧は最終書き込みの新しい順に並べ替え、遅れて届いた古い内容を無視する") {
    val env = new SqliteTestKit.Env()
    val update = ThreadRepository.updateList(env.worker)
    val list = ThreadRepository.list(env.worker)
    for {
      _ <- withThreads(env)
      _ <- list(news)
      _ <- update(thread(1, 5, T + 2))
      bumped <- list(news)
      _ <- update(thread(1, 4, T + 9))
      stale <- list(news)
    } yield {
      assertEquals(bumped, Vector(thread(1, 5, T + 2), thread(2, 1, T + 1)))
      assertEquals(stale, bumped)
    }
  }

  test("スレッドの削除後に遅れて届いた更新は、一覧を読み直した後でも削除したスレッドを戻さない") {
    val env = new SqliteTestKit.Env()
    val update = ThreadRepository.updateList(env.worker)
    val list = ThreadRepository.list(env.worker)
    for {
      _ <- withThreads(env)
      _ <- list(news)
      _ <- ThreadRepository.updateStatus(env.worker)(news, key(2), ThreadStatus.Deleted)
      _ <- update(thread(2, 1, T + 1).copy(status = ThreadStatus.Deleted))
      _ <- update(thread(2, 2, T + 5))
      unloaded <- list(news)
      _ <- update(thread(2, 2, T + 5))
      loaded <- list(news)
    } yield {
      assertEquals(unloaded, Vector(thread(1, 1, T)))
      assertEquals(loaded, unloaded)
    }
  }

  test("一覧に無い新しいスレッドは、BBS D1から読み直して反映する") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- withThreads(env)
      _ <- ThreadRepository.list(env.worker)(news)
      _ <- ThreadRepository.insert(env.worker)(thread(3, 1, T + 2), settings(""))
      _ <- ThreadRepository.updateList(env.worker)(thread(3, 1, T + 2))
      threads <- ThreadRepository.list(env.worker)(news)
    } yield assertEquals(threads.map(_.threadKey), Vector(key(3), key(2), key(1)))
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
      threads <- ThreadRepository.list(env.worker)(news)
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
      _ <- ThreadRepository.list(env.worker)(news).failed
      _ = env.bbs.exec("ALTER TABLE hidden RENAME TO threads")
      threads <- ThreadRepository.list(env.worker)(news)
    } yield assertEquals(threads, Vector.empty)
  }

  test("フィードはスレッドごとに>>1と最新3件を残し、更新の新しい順に返す") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- FeedRepository.putPosts(env.worker)(None, (1 to 6).map(n => feedPost(news, 1, n, T + n)).toVector)
      _ <- FeedRepository.putPosts(env.worker)(None, Vector(feedPost(live, 1, 1, T + 100)))
      threads <- FeedRepository.listThreads(env.worker)(None, 10, 0)
      second <- FeedRepository.listThreads(env.worker)(None, 1, 1)
      newPosts <- FeedRepository.listNewPosts(env.worker)(None, 2)
      _ <- FeedRepository.updateCounts(env.worker)(None, live, key(1), 7, 2)
      counted <- FeedRepository.listThreads(env.worker)(None, 1, 0)
      _ <- FeedRepository.deleteThread(env.worker)(None, news, key(1))
      rest <- FeedRepository.listThreads(env.worker)(None, 10, 0)
      own <- FeedRepository.listThreads(env.worker)(Some(news), 10, 0)
    } yield {
      assertEquals(threads.map(p => (p.boardId, p.resNo)), Vector((live, 1), (news, 1), (news, 4), (news, 5), (news, 6)))
      assertEquals(second.map(_.resNo), Vector(1, 4, 5, 6))
      assertEquals(newPosts.map(p => (p.boardId, p.threadSubject, p.resNo)), Vector((live, title("題名1"), 1), (news, title("題名1"), 6)))
      assertEquals(counted.map(p => (p.pv, p.ccu)), Vector((Some(7), Some(2))))
      assertEquals(rest.map(_.boardId), Vector(live))
      assertEquals(own, Vector.empty, "総合フィードと板のフィードは別のDOに持つ")
    }
  }

  test("フィードは古いレスが遅れて届いても、>>1と最新3件だけを残す") {
    val env = new SqliteTestKit.Env()
    val put = (numbers: Seq[Int]) => FeedRepository.putPosts(env.worker)(None, numbers.map(n => feedPost(news, 1, n, T + n)).toVector)
    for {
      _ <- put(1 to 6)
      _ <- put(Seq(2))
      resent <- FeedRepository.listThreads(env.worker)(None, 10, 0)
      _ <- put(Seq(8))
      _ <- put(Seq(7))
      reordered <- FeedRepository.listThreads(env.worker)(None, 10, 0)
    } yield {
      assertEquals(resent.map(_.resNo), Vector(1, 4, 5, 6))
      assertEquals(reordered.map(_.resNo), Vector(1, 6, 7, 8))
    }
  }

  test("スレッドの削除後に遅れて届いたレスは、総合フィードと板のフィードのどちらにも戻さない") {
    val env = new SqliteTestKit.Env()
    val feeds = Vector(None, Some(news))
    val late = Vector(feedPost(news, 1, 1, T), feedPost(news, 1, 2, T + 5), feedPost(news, 2, 1, T + 1))
    for {
      _ <- withThreads(env)
      _ <- Future.traverse(feeds)(FeedRepository.putPosts(env.worker)(_, late))
      before <- Future.traverse(feeds)(FeedRepository.listThreads(env.worker)(_, 10, 0))
      _ <- ThreadRepository.updateStatus(env.worker)(news, key(1), ThreadStatus.Deleted)
      _ <- Future.traverse(feeds)(FeedRepository.deleteThread(env.worker)(_, news, key(1)))
      _ <- Future.traverse(feeds)(FeedRepository.putPosts(env.worker)(_, late))
      threads <- Future.traverse(feeds)(FeedRepository.listThreads(env.worker)(_, 10, 0))
      posts <- Future.traverse(feeds)(FeedRepository.listNewPosts(env.worker)(_, 10))
    } yield {
      assertEquals(before.map(_.map(p => (p.threadKey, p.resNo))), feeds.map(_ => Vector((key(1), 1), (key(1), 2), (key(2), 1))))
      assertEquals(threads.map(_.map(_.threadKey)), feeds.map(_ => Vector(key(2))))
      assertEquals(posts.map(_.map(_.threadKey)), feeds.map(_ => Vector(key(2))))
    }
  }

  test("停止したスレッドのレスはフィードに載せない") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- withThreads(env)
      _ <- ThreadRepository.updateStatus(env.worker)(news, key(1), ThreadStatus.Stopped)
      _ <- FeedRepository.putPosts(env.worker)(None, Vector(feedPost(news, 1, 1, T)))
      threads <- FeedRepository.listThreads(env.worker)(None, 10, 0)
    } yield assertEquals(threads, Vector.empty)
  }

  test("フィードは500スレッドを超えると更新の古いものから消す") {
    val env = new SqliteTestKit.Env()
    for {
      _ <- FeedRepository.putPosts(env.worker)(None, (1 to 501).map(n => feedPost(news, n, 1, T + n)).toVector)
      threads <- FeedRepository.listThreads(env.worker)(None, 1000, 0)
    } yield {
      assertEquals(threads.length, 500)
      assertEquals(threads.lastOption.map(_.threadKey), Some(key(2)))
    }
  }

  test("スレ立ての履歴は新しい順に直近の件数だけを返す") {
    val env = new SqliteTestKit.Env()
    val first = RegulationRecord(Some(4294967295L), Some("Tokyo"), Some("dev"), T)
    val second = RegulationRecord(None, Some("Osaka"), None, T + 1)
    for {
      _ <- ThreadRepository.addTatesugi(env.worker)(news, first)
      _ <- ThreadRepository.addTatesugi(env.worker)(news, second)
      all <- ThreadRepository.listTatesugi(env.worker)(news, 5)
      latest <- ThreadRepository.listTatesugi(env.worker)(news, 1)
    } yield assertEquals((all, latest), (Vector(second, first), Vector(second)))
  }

  test("SMB48の別リストは期限が切れた記録を追加時に消し、指定した時刻より後だけを返す") {
    val env = new SqliteTestKit.Env()
    def record(at: Long): RegulationRecord = RegulationRecord(Some(2516), Some("Tokyo"), None, at)
    for {
      _ <- RecentPostRepository.addRateRecord(env.worker)(news, record(T), 0)
      _ <- RecentPostRepository.addRateRecord(env.worker)(news, record(T + 1), 0)
      later <- RecentPostRepository.listRateRecords(env.worker)(news, T)
      _ <- RecentPostRepository.addRateRecord(env.worker)(news, record(T + 2), T)
      kept <- RecentPostRepository.listRateRecords(env.worker)(news, 0)
    } yield {
      assertEquals(later, Vector(record(T + 1)))
      assertEquals(kept, Vector(record(T + 2), record(T + 1)))
    }
  }

  test("板の最終投稿時刻は1秒に1回だけ更新し、古い時刻には戻さず、BBSMENUのカテゴリ内を新しい順にする") {
    val env = new SqliteTestKit.Env()
    val other = BoardId.create("aaa").toOption.get
    val update = BoardRepository.updateLastPosted(env.worker)
    def stored(): Seq[Int] = env.bbs.prepare("SELECT last_posted_at - 1800000000000 AS n FROM boards WHERE board_id = 'news'").all().toSeq
      .map(_("n").toString.toInt)
    val second = 1800000000000L
    for {
      category <- BoardRepository.insertCategory(env.worker)("ニュース", 0)
      _ <- BoardRepository.insert(env.worker)(Board(other, "別の板", settings(""), "", category, 0, T, T))
      _ <- BoardRepository.insert(env.worker)(Board(news, "ニュース", settings(""), "", category, 1, T, T))
      before <- BoardRepository.listMenu(env.worker)()
      _ <- update(news, second)
      _ <- update(news, second + 999)
      sameSecond = stored()
      _ <- update(news, second + 1000)
      _ <- update(news, second)
      after <- BoardRepository.listMenu(env.worker)()
    } yield {
      assertEquals(before.map(_.boardId), Vector(other, news))
      assertEquals(sameSecond, Seq(0))
      assertEquals(stored(), Seq(1000))
      assertEquals(after.map(_.boardId), Vector(news, other))
    }
  }
}
