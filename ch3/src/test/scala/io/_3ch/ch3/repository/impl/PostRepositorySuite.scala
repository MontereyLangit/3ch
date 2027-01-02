package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.`do`.{SqliteTestKit, ThreadV2DurableObject}
import io._3ch.ch3.external.sql.SqlRow
import EntityRows.given
import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}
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
      done.flatMap(_ => PostRepository.append(env.worker)(board, key, post(n), log(n), ThreadState.writable(n - 1))).map(_ => ())
    )
      .map(_ => env)
  }

  test("レス番号は渡した値によらず連番になり、範囲と最新件数で読める") {
    for {
      env <- withThread(3)
      number <- PostRepository.append(env.worker)(board, key, post(99), log(99), ThreadState.writable(3))
      all <- PostRepository.listPosts(env.worker)(board, key)
      between <- PostRepository.listPostsBetween(env.worker)(board, key, 2, 3)
      latest <- PostRepository.listLatestPosts(env.worker)(board, key, 2)
      _ = env.evict(name)
      reloaded <- PostRepository.listPosts(env.worker)(board, key)
    } yield {
      assertEquals(number, PostAppend.Appended(4))
      assertEquals(all, Vector(post(1), post(2), post(3), post(99).copy(resNo = 4)))
      assertEquals(between, Vector(post(2), post(3)))
      assertEquals(latest.map(_.resNo), Vector(3, 4))
      assertEquals(reloaded, all)
    }
  }

  test("同じ状態を条件に同時に追記すると、1件だけ成功する") {
    for {
      env <- withThread(1)
      numbers <-
        Future.sequence((1 to 20).map(_ => PostRepository.append(env.worker)(board, key, post(2), log(2), ThreadState.writable(1))))
    } yield {
      assertEquals(numbers.count(_ == PostAppend.Appended(2)), 1)
      assertEquals(numbers.count(_ == PostAppend.Conflict(ThreadState(ThreadStatus.Active, 2))), 19)
    }
  }

  test("重複したスレ立て、存在しないスレへの返信、停止したスレへの書き込みは、追記せず状態を返す") {
    for {
      emptyEnv <- withThread(0)
      missing <- PostRepository.append(emptyEnv.worker)(board, key, post(2), log(2), ThreadState.writable(1))
      env <- withThread(1)
      duplicated <- PostRepository.append(env.worker)(board, key, post(1), log(1), ThreadState.writable(0))
      _ <- PostRepository.updateStatus(env.worker)(board, key, ThreadStatus.Stopped)
      stopped <- PostRepository.append(env.worker)(board, key, post(2), log(2), ThreadState.writable(1))
      posts <- PostRepository.listPosts(env.worker)(board, key)
    } yield {
      assertEquals(missing, PostAppend.Conflict(ThreadState(ThreadStatus.Active, 0)))
      assertEquals(duplicated, PostAppend.Conflict(ThreadState(ThreadStatus.Active, 1)))
      assertEquals(stopped, PostAppend.Conflict(ThreadState(ThreadStatus.Stopped, 1)))
      assertEquals(posts.length, 1)
    }
  }

  test("連合から届いた同じ投稿は、スレッドの状態によらず追記せず、移動した後も保存済みのレス番号を返す") {
    val target = ThreadKey.create(T / 1000 + 1).toOption.get
    val remote = post(2).copy(objectId = Some("https://remote.example/1"))
    def append(env: SqliteTestKit.Env, at: ThreadKey, last: Int, value: Post = remote) =
      PostRepository.append(env.worker)(board, at, value, log(2), ThreadState.writable(last))
    for {
      env <- withThread(1)
      first <- append(env, key, 1)
      again <- append(env, key, 2)
      other <- append(env, key, 2, remote.copy(objectId = Some("https://remote.example/2")))
      _ <- PostRepository.updateStatus(env.worker)(board, key, ThreadStatus.Stopped)
      stopped <- append(env, key, 0)
      posts <- PostRepository.listPosts(env.worker)(board, key)
      _ <- PostRepository.importPosts(env.worker)((board, key), board, target, posts, Vector.empty)
      moved <- append(env, target, 3)
    } yield {
      assertEquals((first, other), (PostAppend.Appended(2), PostAppend.Appended(3)))
      assertEquals(Seq(again, stopped, moved), Seq.fill(3)(PostAppend.Stored(2)))
      assertEquals(posts.map(_.objectId), Vector(None, remote.objectId, Some("https://remote.example/2")))
    }
  }

  test("投稿者情報を保存できないときはレスも保存しない") {
    for {
      env <- withThread(1)
      failed <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = 0), ThreadState.writable(1)).failed
      posts <- PostRepository.listPosts(env.worker)(board, key)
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
      posts <- PostRepository.listPosts(env.worker)(board, key)
    } yield {
      assertEquals((replaced, absent), (true, false))
      assertEquals(posts, Vector(hidden.copy(subject = Some(title("題名")), createdAt = T + 1, isRevised = true)))
    }
  }

  test("追記は >>1 の本文の末尾にだけ足す") {
    for {
      env <- withThread(2)
      before <- PostRepository.listPosts(env.worker)(board, key)
      appended <- PostRepository.appendToFirstPost(env.worker)(board, key, "追記")
      after <- PostRepository.listPosts(env.worker)(board, key)
    } yield {
      assert(appended)
      assertEquals(after, before.map(row => if (row.resNo == 1) row.copy(message = row.message + "追記", isRevised = true) else row))
    }
  }

  test("投稿者情報はレス番号・投稿者で引け、連投を数えられる") {
    for {
      env <- withThread(2)
      _ <- PostRepository.append(env.worker)(board, key, post(3), log(3, account = "b").copy(ip = None), ThreadState.writable(2))
      found <- PostRepository.findPosterLog(env.worker)(board, key, 2)
      absent <- PostRepository.findPosterLog(env.worker)(board, key, 9)
      byAccount <- PostRepository.listPosterLogs(env.worker)(board, key, Some("b"), None)
      none <- PostRepository.listPosterLogs(env.worker)(board, key, None, None)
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
        ThreadState.writable(0)
      )
      _ <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = future), ThreadState.writable(1))
      scheduled = env.state(name).alarm
      _ = { env.state(name).alarm = None }
      _ <- new ThreadV2DurableObject(env.state(name).state, env.worker).alarm().toFuture
      expired <- PostRepository.findPosterLog(env.worker)(board, key, 1)
      kept <- PostRepository.findPosterLog(env.worker)(board, key, 2)
      posts <- PostRepository.listPosts(env.worker)(board, key)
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
      _ <- PostRepository.append(env.worker)(board, key, post(2), log(2, expiresAt = T + 100), ThreadState.writable(1))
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
    val expected = SqlRow[ThreadState].encode(ThreadState.writable(0))
    for {
      env <- withThread(1)
      stub = env.worker.THREAD_DO.get(env.worker.THREAD_DO.idFromName(name))
      result <- stub.append(SqlRow[Post].encode(post(1)), SqlRow[PosterLog].encode(log(1)), expected).toFuture
      posts <- PostRepository.listPosts(env.worker)(board, key)
    } yield {
      assert(result.resNo.isEmpty)
      assertEquals(SqlRow[ThreadState].decode(result.state), ThreadState(ThreadStatus.Active, 1))
      assertEquals(posts, Vector(post(1)))
    }
  }

  test("取り込みは番号と投稿者情報を保ち、レスのあるスレには取り込まず、同じ移動元の再実行だけを見分ける") {
    val target = ThreadKey.create(T / 1000 + 1).toOption.get
    val logs = Vector(log(2))
    val posts = Vector(post(1), post(2))
    for {
      env <- withThread(0)
      imported <- PostRepository.importPosts(env.worker)((board, key), board, target, posts, logs)
      again <- PostRepository.importPosts(env.worker)((board, key), board, target, Vector(post(1)), Vector.empty)
      other <- PostRepository.importPosts(env.worker)((board, target), board, target, posts, logs)
      stored <- PostRepository.listPosts(env.worker)(board, target)
      storedLogs <- PostRepository.listAllPosterLogs(env.worker)(board, target)
      next <- PostRepository.append(env.worker)(board, target, post(3), log(3), ThreadState.writable(2))
    } yield {
      assertEquals((imported, again, other), (true, true, false))
      assertEquals(stored, posts)
      assertEquals(storedLogs, logs)
      assertEquals(next, PostAppend.Appended(3))
    }
  }
}
