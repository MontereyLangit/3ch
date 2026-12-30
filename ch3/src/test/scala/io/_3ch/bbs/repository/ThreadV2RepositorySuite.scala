package io._3ch.bbs.repository

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.durable.{SqliteTestKit, ThreadV2DurableObject}
import io._3ch.common.domain.{BoardId, ThreadKey}
import io._3ch.common.domain.posting.ThreadWriteRejection
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** ThreadV2DurableObject を、Worker 側のリポジトリから node:sqlite 上で確かめる */
class ThreadV2RepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val board = BoardId.create("news").toOption.get
  private val key = ThreadKey.create(T / 1000).toOption.get
  private val name = s"news/${T / 1000}"

  private def post(n: Int): Post = Post(n, "774", "", "日付", "ID:a", s"本文$n", Option.when(n == 1)("題名"), T + n)
  private def log(n: Int, account: String = "a", expiresAt: Long = Long.MaxValue / 2048): PosterLog = PosterLog(
    n,
    Some(account),
    Some("ses"),
    None,
    Some("203.0.113.1"),
    Some(50000),
    None,
    None,
    Some(64500),
    None,
    Some("13"),
    None,
    None,
    T + n,
    expiresAt
  )

  private def withThread(count: Int): Future[(SqliteTestKit.Env, ThreadV2Repository)] = {
    val env = new SqliteTestKit.Env()
    val repository = new ThreadV2Repository(board, key, env.worker)
    (1 to count).foldLeft(Future.unit)((done, n) => done.flatMap(_ => repository.append(post(n), log(n), creating = n == 1)).map(_ => ()))
      .map(_ => (env, repository))
  }

  test("レス番号は渡した値によらず連番になり、範囲と最新件数で読める") {
    for {
      (env, thread) <- withThread(3)
      number <- thread.append(post(99), log(99), creating = false)
      all <- thread.findPosts()
      between <- thread.findPostsBetween(2, 3)
      latest <- thread.findLatestPosts(2)
      _ = env.evict(name)
      reloaded <- new ThreadV2Repository(board, key, env.worker).findPosts()
    } yield {
      assertEquals(number, Right(4))
      assertEquals(all, Vector(post(1), post(2), post(3), post(99).copy(resNo = 4)))
      assertEquals(between, Vector(post(2), post(3)))
      assertEquals(latest.map(_.resNo), Vector(3, 4))
      assertEquals(reloaded, all)
    }
  }

  test("同時に追記してもレス番号は重ならない") {
    for {
      (_, thread) <- withThread(1)
      numbers <- Future.sequence((1 to 20).map(_ => thread.append(post(2), log(2), creating = false)))
    } yield assertEquals(numbers.flatMap(_.toOption).sorted, (2 to 21).toVector)
  }

  test("重複したスレ立て、存在しないスレへの返信、停止したスレへの書き込みを拒否する") {
    for {
      (_, empty) <- withThread(0)
      missing <- empty.append(post(2), log(2), creating = false)
      (_, thread) <- withThread(1)
      duplicated <- thread.append(post(1), log(1), creating = true)
      _ <- thread.updateStatus(ThreadStatus.Stopped)
      stopped <- thread.append(post(2), log(2), creating = false)
      posts <- thread.findPosts()
    } yield {
      assertEquals(missing, Left(ThreadWriteRejection.Missing))
      assertEquals(duplicated, Left(ThreadWriteRejection.DuplicateKey))
      assertEquals(stopped, Left(ThreadWriteRejection.Unavailable))
      assertEquals(posts.length, 1)
    }
  }

  test("投稿者情報を保存できないときはレスも保存しない") {
    for {
      (_, thread) <- withThread(1)
      failed <- thread.append(post(2), log(2, expiresAt = 0), creating = false).failed
      posts <- thread.findPosts()
    } yield {
      assert(failed.toString.contains("CHECK"))
      assertEquals(posts.length, 1)
    }
  }

  test("あぼーんは表示内容だけを差し替え、題名と書き込み時刻を残す") {
    val hidden = Post(1, "あぼーん", "あぼーん", "あぼーん", "", "あぼーん", None, 0)
    for {
      (_, thread) <- withThread(1)
      replaced <- thread.replacePost(hidden)
      absent <- thread.replacePost(hidden.copy(resNo = 5))
      posts <- thread.findPosts()
    } yield {
      assertEquals((replaced, absent), (true, false))
      assertEquals(posts, Vector(hidden.copy(subject = Some("題名"), createdAt = T + 1)))
    }
  }

  test("投稿者情報はレス番号・投稿者で引け、連投を数えられる") {
    for {
      (_, thread) <- withThread(2)
      _ <- thread.append(post(3), log(3, account = "b").copy(ip = None), creating = false)
      found <- thread.findPosterLog(2)
      absent <- thread.findPosterLog(9)
      byAccount <- thread.findPosterLogs(Some("b"), None)
      none <- thread.findPosterLogs(None, None)
      count <- thread.countRecentPosts(T, 2, Some("a"), Some("203.0.113.1"))
    } yield {
      assertEquals((found, absent), (Some(log(2)), None))
      assertEquals(byAccount.map(_.resNo), Vector(3))
      assertEquals(none, Vector.empty)
      assertEquals(count, ThreadPostCount(2, 1, 1))
    }
  }

  test("アラームは保存期限が切れた投稿者情報だけを消し、次の期限に設定し直す") {
    val env = new SqliteTestKit.Env()
    val thread = new ThreadV2Repository(board, key, env.worker)
    val future = Long.MaxValue / 2048
    for {
      _ <- thread.append(post(1), log(1, expiresAt = T + 100).copy(createdAt = 1, expiresAt = 2), creating = true)
      _ <- thread.append(post(2), log(2, expiresAt = future), creating = false)
      scheduled = env.state(name).alarm
      _ = { env.state(name).alarm = None }
      _ <- new ThreadV2DurableObject(env.state(name).state, env.worker).alarm().toFuture
      expired <- thread.findPosterLog(1)
      kept <- thread.findPosterLog(2)
      posts <- thread.findPosts()
    } yield {
      assertEquals(scheduled, Some(2d))
      assertEquals(env.state(name).alarm, Some(future.toDouble))
      assertEquals((expired, kept.map(_.resNo), posts.length), (None, Some(2), 2))
    }
  }

  test("PV数と状態は、書き込みが無くても初期値から始まる") {
    for {
      (_, thread) <- withThread(0)
      initial <- thread.findMeta()
      first <- thread.addPageViews(2)
      second <- thread.addPageViews(3)
      _ <- thread.updateStatus(ThreadStatus.Deleted)
      meta <- thread.findMeta()
    } yield {
      assertEquals(initial, ThreadMeta(0, ThreadStatus.Active))
      assertEquals((first, second), (2, 5))
      assertEquals(meta, ThreadMeta(5, ThreadStatus.Deleted))
    }
  }
}
