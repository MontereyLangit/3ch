package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.entity.*
import io._3ch.bbs.`do`.{SqliteTestKit, ThreadV2DurableObject}
import io._3ch.bbs.external.sql.SqlRow
import EntityRows.given
import io._3ch.common.model.{BoardId, ThreadKey, ThreadTitle}
import io._3ch.common.model.posting.ThreadWriteRejection
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** ThreadV2DurableObject を、Worker 側のリポジトリから node:sqlite 上で確かめる */
class PostRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val board = BoardId.create("news").toOption.get
  private val key = ThreadKey.create(T / 1000).toOption.get
  private val name = s"news/${T / 1000}"

  private def title(text: String): ThreadTitle = ThreadTitle.create(text).toOption.get
  private def post(n: Int): Post = Post(n, "774", "", "日付", "ID:a", s"本文$n", Option.when(n == 1)(title("題名")), T + n)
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

  private def withThread(count: Int): Future[SqliteTestKit.Env] = {
    val env = new SqliteTestKit.Env()
    (1 to count).foldLeft(Future.unit)((done, n) =>
      done.flatMap(_ => PostRepository.append(env.worker)(board, key, post(n), log(n), creating = n == 1)).map(_ => ())
    )
      .map(_ => env)
  }

  test("レス番号は渡した値によらず連番になり、範囲と最新件数で読める") {
    for {
      env <- withThread(3)
      number <- PostRepository.append(env.worker)(board, key, post(99), log(99), creating = false)
      all <- PostRepository.findPosts(env.worker)(board, key)
      between <- PostRepository.findPostsBetween(env.worker)(board, key, 2, 3)
      latest <- PostRepository.findLatestPosts(env.worker)(board, key, 2)
      _ = env.evict(name)
      reloaded <- PostRepository.findPosts(env.worker)(board, key)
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
      env <- withThread(1)
      numbers <- Future.sequence((1 to 20).map(_ => PostRepository.append(env.worker)(board, key, post(2), log(2), creating = false)))
    } yield assertEquals(numbers.flatMap(_.toOption).sorted, (2 to 21).toVector)
  }

  test("重複したスレ立て、存在しないスレへの返信、停止したスレへの書き込みを拒否する") {
    for {
      emptyEnv <- withThread(0)
      missing <- PostRepository.append(emptyEnv.worker)(board, key, post(2), log(2), creating = false)
      env <- withThread(1)
      duplicated <- PostRepository.append(env.worker)(board, key, post(1), log(1), creating = true)
      _ <- PostRepository.updateStatus(env.worker)(board, key, ThreadStatus.Stopped)
      stopped <- PostRepository.append(env.worker)(board, key, post(2), log(2), creating = false)
      posts <- PostRepository.findPosts(env.worker)(board, key)
    } yield {
      assertEquals(missing, Left(ThreadWriteRejection.Missing))
      assertEquals(duplicated, Left(ThreadWriteRejection.DuplicateKey))
      assertEquals(stopped, Left(ThreadWriteRejection.Unavailable))
      assertEquals(posts.length, 1)
    }
  }

  test("投稿者情報を保存できないときはレスも保存しない") {
    for {
      env <- withThread(1)
      failed <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = 0), creating = false).failed
      posts <- PostRepository.findPosts(env.worker)(board, key)
    } yield {
      assert(failed.toString.contains("CHECK"))
      assertEquals(posts.length, 1)
    }
  }

  test("あぼーんは表示内容だけを差し替え、題名と書き込み時刻を残す") {
    val hidden = Post(1, "あぼーん", "あぼーん", "あぼーん", "", "あぼーん", None, 0)
    for {
      env <- withThread(1)
      replaced <- PostRepository.replacePost(env.worker)(board, key, hidden)
      absent <- PostRepository.replacePost(env.worker)(board, key, hidden.copy(resNo = 5))
      posts <- PostRepository.findPosts(env.worker)(board, key)
    } yield {
      assertEquals((replaced, absent), (true, false))
      assertEquals(posts, Vector(hidden.copy(subject = Some(title("題名")), createdAt = T + 1)))
    }
  }

  test("投稿者情報はレス番号・投稿者で引け、連投を数えられる") {
    for {
      env <- withThread(2)
      _ <- PostRepository.append(env.worker)(board, key, post(3), log(3, account = "b").copy(ip = None), creating = false)
      found <- PostRepository.findPosterLog(env.worker)(board, key, 2)
      absent <- PostRepository.findPosterLog(env.worker)(board, key, 9)
      byAccount <- PostRepository.findPosterLogs(env.worker)(board, key, Some("b"), None)
      none <- PostRepository.findPosterLogs(env.worker)(board, key, None, None)
      count <- PostRepository.countRecentPosts(env.worker)(board, key, T, 2, Some("a"), Some("203.0.113.1"))
    } yield {
      assertEquals((found, absent), (Some(log(2)), None))
      assertEquals(byAccount.map(_.resNo), Vector(3))
      assertEquals(none, Vector.empty)
      assertEquals(count, ThreadPostCount(2, 1, 1))
    }
  }

  test("アラームは保存期限が切れた投稿者情報だけを消し、次の期限に設定し直す") {
    val env = new SqliteTestKit.Env()
    val future = Long.MaxValue / 2048
    for {
      _ <- PostRepository.append(env.worker)(
        board,
        key,
        post(1),
        log(1, expiresAt = T + 100).copy(createdAt = 1, expiresAt = 2),
        creating = true
      )
      _ <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = future), creating = false)
      scheduled = env.state(name).alarm
      _ = { env.state(name).alarm = None }
      _ <- new ThreadV2DurableObject(env.state(name).state, env.worker).alarm().toFuture
      expired <- PostRepository.findPosterLog(env.worker)(board, key, 1)
      kept <- PostRepository.findPosterLog(env.worker)(board, key, 2)
      posts <- PostRepository.findPosts(env.worker)(board, key)
    } yield {
      assertEquals(scheduled, Some(2d))
      assertEquals(env.state(name).alarm, Some(future.toDouble))
      assertEquals((expired, kept.map(_.resNo), posts.length), (None, Some(2), 2))
    }
  }

  test("後のレスの保存期限が先に来るときは、早い方の期限にアラームを設定する") {
    for {
      env <- withThread(1)
      first = env.state(name).alarm
      _ <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = T + 100), creating = false)
    } yield {
      assertEquals(first, Some((Long.MaxValue / 2048).toDouble))
      assertEquals(env.state(name).alarm, Some((T + 100).toDouble))
    }
  }

  test("PV数と状態は、書き込みが無くても初期値から始まる") {
    for {
      env <- withThread(0)
      initial <- PostRepository.findMeta(env.worker)(board, key)
      first <- PostRepository.addPageViews(env.worker)(board, key, 2)
      second <- PostRepository.addPageViews(env.worker)(board, key, 3)
      _ <- PostRepository.updateStatus(env.worker)(board, key, ThreadStatus.Deleted)
      meta <- PostRepository.findMeta(env.worker)(board, key)
    } yield {
      assertEquals(initial, ThreadMeta(0, ThreadStatus.Active))
      assertEquals((first, second), (2, 5))
      assertEquals(meta, ThreadMeta(5, ThreadStatus.Deleted))
    }
  }

  test("DOは条件にしたスレッドの状態と違えば追記せず、追記前の状態を返す") {
    val expected = SqlRow[ThreadState].encode(ThreadState.writable(creating = true))
    for {
      env <- withThread(1)
      stub = env.worker.THREAD_DO.get(env.worker.THREAD_DO.idFromName(name))
      result <- stub.append(SqlRow[Post].encode(post(1)), SqlRow[PosterLog].encode(log(1)), expected).toFuture
      posts <- PostRepository.findPosts(env.worker)(board, key)
    } yield {
      assert(result.resNo.isEmpty)
      assertEquals(SqlRow[ThreadState].decode(result.state), ThreadState(ThreadStatus.Active, exists = true))
      assertEquals(posts, Vector(post(1)))
    }
  }

  test("取り込みは番号と投稿者情報を保ち、レスのあるスレには取り込まない") {
    val target = ThreadKey.create(T / 1000 + 1).toOption.get
    val logs = Vector(log(2))
    val posts = Vector(post(1), post(2))
    for {
      env <- withThread(0)
      imported <- PostRepository.importPosts(env.worker)(board, target, posts, logs)
      again <- PostRepository.importPosts(env.worker)(board, target, Vector(post(1)), Vector.empty)
      stored <- PostRepository.findPosts(env.worker)(board, target)
      storedLogs <- PostRepository.findAllPosterLogs(env.worker)(board, target)
      next <- PostRepository.append(env.worker)(board, target, post(3), log(3), creating = false)
    } yield {
      assertEquals((imported, again), (true, false))
      assertEquals(stored, posts)
      assertEquals(storedLogs, logs)
      assertEquals(next, Right(3))
    }
  }
}
