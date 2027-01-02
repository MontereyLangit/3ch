package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.`do`.SqliteTestKit
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * BBS D1 と LOGGING D1（掲示板側）のリポジトリのテスト
  *
  * migrations/ を適用した SQLite で確かめる
  */
class BbsRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get
  private def key(value: Long): ThreadKey = ThreadKey.create(value).toOption.get
  private val now = key(T / 1000)

  private def title(text: String): ThreadTitle = ThreadTitle.create(text).toOption.get
  private def settings(text: String): BbsSettings = BbsSettings.parse(text, "\n")

  private def thread(board: BoardId, threadKey: ThreadKey, subject: String, postedAt: Long): Thread =
    Thread(board, threadKey, title(subject), None, 1, 0, 0, ThreadStatus.Active, postedAt)

  private def catalogs(): Future[WorkerEnv] = {
    val env = SqliteTestKit.databaseEnv("bbs")
    for {
      first <- BoardRepository.insertCategory(env)("ニュース", 2)
      second <- BoardRepository.insertCategory(env)("実況", 1)
      _ <- BoardRepository.insert(env)(Board(news, "ニュース速報", settings("BBS_TITLE=ニュース速報"), "", first, 0, T, T))
      _ <- BoardRepository.insert(env)(Board(live, "なんでも実況", settings(""), "", second, 0, T, T))
      _ <- BoardRepository.insert(env)(Board(BoardId.create("924").toOption.get, "全板共通", settings(""), "", None, 0, T, T))
    } yield env
  }

  test("BBSMENU はカテゴリと板の並び順で、カテゴリの無い板を除く") {
    for {
      env <- catalogs()
      categories <- BoardRepository.listCategories(env)()
      menu <- BoardRepository.listMenu(env)()
      updated <- BoardRepository.updateSettings(env)(news, "速報", settings("A=1"), "ルール", T + 1)
      missing <- BoardRepository.updateSettings(env)(BoardId.create("none").toOption.get, "", settings(""), "", T)
      board <- BoardRepository.find(env)(news)
      absent <- BoardRepository.find(env)(BoardId.create("none").toOption.get)
    } yield {
      assertEquals(categories.map(_.name), Vector("実況", "ニュース"))
      assertEquals(menu.map(_.boardId), Vector(live, news))
      assertEquals((updated, missing), (true, false))
      assertEquals(board, Some(Board(news, "速報", settings("A=1"), "ルール", Some(1), 0, T, T + 1)))
      assertEquals(absent, None)
    }
  }

  test("板設定は記載順と空の値を保って読み書きでき、<DIR_NAME> は板IDに置き換えて保存する") {
    val written = BbsSettings.create("Z=1\nBBS_TITLE=<DIR_NAME>＠3ch掲示板\nEMPTY=\nA=b=<>c\n", news)
    for {
      env <- catalogs()
      _ <- BoardRepository.updateSettings(env)(news, "速報", written, "", T)
      found <- BoardRepository.find(env)(news)
      empty <- BoardRepository.find(env)(live)
    } yield {
      assertEquals(
        found.map(_.settingTxt.value.toList),
        Some(List("Z" -> "1", "BBS_TITLE" -> "news＠3ch掲示板", "EMPTY" -> "", "A" -> "b=<>c"))
      )
      assertEquals(empty.map(_.settingTxt), Some(settings("")))
    }
  }

  test("スレッドの追加は同じキーを拒否し、書き込みの反映は古い内容を無視する") {
    for {
      env <- catalogs()
      inserted <- ThreadRepository.insert(env)(thread(news, now, "題名", T), settings("BBS_ID=1"))
      duplicated <- ThreadRepository.insert(env)(thread(news, now, "別", T), settings(""))
      updated <- ThreadRepository.updatePosted(env)(news, now, 3, 10, 2, T + 5)
      stale <- ThreadRepository.updatePosted(env)(news, now, 2, 9, 1, T + 4)
      found <- ThreadRepository.find(env)(news, now)
      initial <- ThreadRepository.findSettings(env)(news, now)
      _ <- ThreadRepository.updateSettings(env)(news, now, settings("BBS_ID=2"))
      changed <- ThreadRepository.findSettings(env)(news, now)
      conflict <- ThreadRepository.compareSettings(env)(news, now, settings("BBS_ID=1"), settings("BBS_ID=3"))
      applied <- ThreadRepository.compareSettings(env)(news, now, settings("BBS_ID=2"), settings("BBS_ID=4"))
    } yield {
      assertEquals((inserted, duplicated, updated, stale), (true, false, true, false))
      assertEquals(found, Some(thread(news, now, "題名", T + 5).copy(resnum = 3, pv = 10, ccu = 2)))
      assertEquals(initial, Some(ThreadSettings(settings("BBS_TITLE=ニュース速報"), settings("BBS_ID=1"), title("題名"), ThreadStatus.Active)))
      assertEquals((conflict, applied), (false, true))
      assertEquals(changed.map(_.threadSettingTxt), Some(settings("BBS_ID=2")))
    }
  }

  test("一覧は板・全板・カテゴリ・勢い・語句で取得でき、削除したスレッドを含まない") {
    val old = key(T / 1000 - 90000)
    for {
      env <- catalogs()
      _ <- ThreadRepository.insert(env)(thread(news, old, "古いスレ", T - 1000), settings(""))
      _ <- ThreadRepository.insert(env)(thread(news, now, "新しいスレ #tag", T), settings(""))
      _ <- ThreadRepository.insert(env)(thread(live, now, "実況スレ", T + 1000), settings(""))
      _ <- ThreadRepository.updatePosted(env)(news, old, 1000, 0, 0, T - 1000)
      byBoard <- ThreadRepository.listByBoard(env)(news, 10)
      recent <- ThreadRepository.listRecent(env)(None, 10)
      byCategory <- ThreadRepository.listByCategory(env)(1, None, 10)
      trending <- ThreadRepository.listTrending(env)(T - 9999, T + 3600000, 1)
      searched <- ThreadRepository.search(env)("#tag", None, 10)
      deleted <- ThreadRepository.updateStatus(env)(news, now, ThreadStatus.Deleted)
      rest <- ThreadRepository.listByBoard(env)(news, 10)
    } yield {
      assertEquals(byBoard.map(_.threadKey), Vector(now, old))
      assertEquals(recent.map(_.boardId), Vector(live, news, news))
      assertEquals(byCategory.map(_.threadKey), Vector(now, old))
      assertEquals(trending.map(_.threadKey), Vector(old))
      assertEquals(searched.map(_.subject), Vector(title("新しいスレ #tag")))
      assert(deleted)
      assertEquals(rest.map(_.threadKey), Vector(old))
    }
  }

  test("同じ時刻に更新されたスレッドも、1件ずつのページで漏れなく重複なく読める") {
    def pages(find: Option[ThreadCursor] => Future[Vector[Thread]]): Future[Vector[Thread]] = {
      def next(after: Option[ThreadCursor], read: Vector[Thread]): Future[Vector[Thread]] = find(after).flatMap { page =>
        page.lastOption.fold(Future.successful(read))(last => next(Some(last.cursor), read ++ page))
      }
      next(None, Vector.empty)
    }
    val threads = Vector(
      thread(news, key(T / 1000 + 3), "スレ", 100),
      thread(news, key(T / 1000 + 1), "スレ", 100),
      thread(live, key(T / 1000 + 2), "スレ", 100),
      thread(news, key(T / 1000 + 2), "スレ", 90)
    )
    for {
      env <- catalogs()
      _ <- Future.sequence(threads.reverse.map(ThreadRepository.insert(env)(_, settings(""))))
      recent <- pages(ThreadRepository.listRecent(env)(_, 1))
      searched <- pages(ThreadRepository.search(env)("スレ", _, 1))
      byCategory <- pages(ThreadRepository.listByCategory(env)(1, _, 1))
    } yield {
      assertEquals(recent, threads)
      assertEquals(searched, threads)
      assertEquals(byCategory, threads.filter(_.boardId == news))
    }
  }

  test("スレ立て規制の判定では、9桁の旧キーを古いスレッドとして扱う") {
    val ancient = key(999999999L)
    val since = key(T / 1000 - 3600)
    for {
      env <- catalogs()
      none <- ThreadRepository.findLatestKey(env)(news, now)
      _ <- ThreadRepository.insert(env)(thread(news, ancient, "2001年のスレ", T).copy(createrId = Some("ID:a")), settings(""))
      _ <- ThreadRepository.insert(env)(thread(news, now, "題名", T).copy(createrId = Some("ID:a")), settings(""))
      _ <- ThreadRepository.insert(env)(thread(news, key(9999999999L), "全板共通スレッド", T), settings(""))
      latest <- ThreadRepository.findLatestKey(env)(news, now)
      same <- ThreadRepository.existsSubject(env)(news, title("題名"), since)
      past <- ThreadRepository.existsSubject(env)(news, title("2001年のスレ"), since)
      count <- ThreadRepository.countCreated(env)(news, since, Some("ID:a"))
      others <- ThreadRepository.countCreated(env)(news, since, None)
    } yield {
      assertEquals(none, None)
      assertEquals(latest, Some(now))
      assertEquals((same, past), (true, false))
      assertEquals(count, ThreadCreationCount(2, 1))
      assertEquals(others, ThreadCreationCount(2, 0))
    }
  }

  private def recent(resNo: Int, createdAt: Long, account: String, ip: Option[String], hash: String): RecentPost = RecentPost(
    news,
    now,
    resNo,
    "774",
    "",
    "",
    "",
    s"本文$resNo",
    Option.when(resNo == 1)(title("題名")),
    Some(1),
    Some(hash),
    Some(account),
    None,
    ip,
    None,
    None,
    None,
    Some(4294967295L),
    None,
    Some("13"),
    None,
    None,
    createdAt,
    T + 86400000L * 90
  )

  test("直近書き込みは再送を無視し、連投と CoPiPe の判定に使える") {
    val env = SqliteTestKit.databaseEnv("logging")
    val posts = RecentPostRepository
    for {
      _ <- posts.insert(env)(recent(1, T, "a", Some("ip1"), "h1"))
      _ <- posts.insert(env)(recent(1, T, "b", None, "h9"))
      _ <- posts.insert(env)(recent(2, T + 1000, "b", Some("ip1"), "h2"))
      _ <- posts.insert(env)(recent(3, T + 2000, "a", None, "h1"))
      latest <- posts.listLatest(env)(2)
      count <- posts.countRecent(env)(T - 1, 200, Some("a"), Some("ip1"), Some("h1"))
      unknown <- posts.countRecent(env)(T - 1, 200, None, None, None)
      copied <- posts.findLastCopy(env)("h1", 1, T + 3000)
      otherLevel <- posts.findLastCopy(env)("h1", 2, T + 3000)
      expired <- posts.findLastCopy(env)("h1", 1, T + 86400000L + 2000)
      removed <- posts.deleteOld(env)(T + 7200000, 2)
      kept <- posts.listLatest(env)(10)
      purged <- posts.deleteExpired(env)(T + 86400000L * 90)
    } yield {
      assertEquals(latest, Vector(recent(3, T + 2000, "a", None, "h1"), recent(2, T + 1000, "b", Some("ip1"), "h2")))
      assertEquals(count, RecentPostCount(3, 2, 2, 2))
      assertEquals(unknown, RecentPostCount(3, 0, 0, 0))
      assertEquals(copied, Some(T + 2000))
      assertEquals((otherLevel, expired), (None, None))
      assertEquals(removed, 1)
      assertEquals(kept.map(_.resNo), Vector(3, 2))
      assertEquals(purged, 2)
    }
  }

  test("投稿者は全板、スレ立ては指定した板の、期間内の書き込みを新しい順に指定の件数まで読む") {
    val env = SqliteTestKit.databaseEnv("logging")
    val posts = RecentPostRepository
    for {
      _ <- posts.insert(env)(recent(1, T, "a", Some("ip1"), "h1"))
      _ <- posts.insert(env)(recent(2, T + 1000, "b", Some("ip2"), "h2"))
      _ <- posts.insert(env)(recent(3, T + 2000, "c", None, "h3"))
      _ <- posts.insert(env)(recent(4, T + 3000, "d", None, "h4").copy(boardId = live))
      all <- posts.listPosters(env)(T, 10)
      limited <- posts.listPosters(env)(T, 1)
      since <- posts.listPosters(env)(T + 1, 10)
      creators <- posts.listThreadCreators(env)(news, T, 10)
      old <- posts.listThreadCreators(env)(news, T + 1, 10)
    } yield {
      assertEquals(all.map(_.accountId), Vector(Some("d"), Some("c"), Some("b"), Some("a")))
      assertEquals(limited.map(_.boardId), Vector(live))
      assertEquals(since.map(_.ip), Vector(None, None, Some("ip2")))
      assertEquals(creators.map(_.createdAt), Vector(T))
      assertEquals(old, Vector.empty)
    }
  }

  test("板の追加は既存の板を変えず、設定の差し替えは読み込んだ後の更新と競合したら書かない") {
    val board = Board(news, "先客", settings("A=1"), "案内", None, 0, T, T)
    for {
      env <- catalogs()
      duplicated <- BoardRepository.insert(env)(board)
      loaded <- BoardRepository.find(env)(news).map(_.get)
      // 同じ時刻の更新でも updated_at は進む
      replaced <- BoardRepository.replaceSettings(env)(loaded, "新", settings("A=2"), T)
      stale <- BoardRepository.replaceSettings(env)(loaded, "旧", settings("A=3"), T + 5)
      found <- BoardRepository.find(env)(news)
    } yield {
      assertEquals((duplicated, loaded.title), (false, "ニュース速報"))
      assertEquals((replaced, stale), (true, false))
      assertEquals(found, Some(loaded.copy(title = "新", settingTxt = settings("A=2"), updatedAt = T + 1)))
    }
  }

  test("削除したスレッドのキーだけを板ごとに読む") {
    val removed = key(T / 1000 - 1)
    for {
      env <- catalogs()
      _ <- ThreadRepository.insert(env)(thread(news, now, "残す", T), settings(""))
      _ <- ThreadRepository.insert(env)(thread(news, removed, "消す", T), settings(""))
      _ <- ThreadRepository.insert(env)(thread(live, now, "別の板", T), settings(""))
      _ <- ThreadRepository.updateStatus(env)(news, removed, ThreadStatus.Deleted)
      _ <- ThreadRepository.updateStatus(env)(live, now, ThreadStatus.Deleted)
      keys <- ThreadRepository.listKeys(env)(news, ThreadStatus.Deleted)
    } yield assertEquals(keys, Vector(removed))
  }
}
