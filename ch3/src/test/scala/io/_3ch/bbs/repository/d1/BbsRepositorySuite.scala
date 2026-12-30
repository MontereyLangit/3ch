package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.common.domain.{BoardId, ThreadKey}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** BBS D1 と LOGGING D1（掲示板側）のリポジトリを、migrations/ を適用した SQLite で確かめる */
class BbsRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get
  private def key(value: Long): ThreadKey = ThreadKey.create(value).toOption.get
  private val now = key(T / 1000)

  private def thread(board: BoardId, threadKey: ThreadKey, subject: String, postedAt: Long): Thread =
    Thread(board, threadKey, subject, None, 1, 0, 0, ThreadStatus.Active, postedAt)

  private def catalogs(): Future[(BoardCatalogRepository, ThreadCatalogRepository)] = {
    val sql = SqliteTestKit.migratedD1("bbs")
    val boards = new BoardCatalogRepository(sql)
    for {
      first <- boards.insertCategory("ニュース", 2)
      second <- boards.insertCategory("実況", 1)
      _ <- boards.insert(Board(news, "ニュース速報", "BBS_TITLE=ニュース速報", "", first, 0, T, T))
      _ <- boards.insert(Board(live, "なんでも実況", "", "", second, 0, T, T))
      _ <- boards.insert(Board(BoardId.create("924").toOption.get, "全板共通", "", "", None, 0, T, T))
    } yield (boards, new ThreadCatalogRepository(sql))
  }

  test("BBSMENU はカテゴリと板の並び順で、カテゴリの無い板を除く") {
    for {
      (boards, _) <- catalogs()
      categories <- boards.findCategories()
      menu <- boards.findMenu()
      updated <- boards.updateSettings(news, "速報", "A=1", "ルール", T + 1)
      missing <- boards.updateSettings(BoardId.create("none").toOption.get, "", "", "", T)
      board <- boards.find(news)
      absent <- boards.find(BoardId.create("none").toOption.get)
    } yield {
      assertEquals(categories.map(_.name), Vector("実況", "ニュース"))
      assertEquals(menu.map(_.boardId), Vector(live, news))
      assertEquals((updated, missing), (true, false))
      assertEquals(board, Some(Board(news, "速報", "A=1", "ルール", Some(1), 0, T, T + 1)))
      assertEquals(absent, None)
    }
  }

  test("スレッドの追加は同じキーを拒否し、書き込みの反映は古い内容を無視する") {
    for {
      (_, threads) <- catalogs()
      inserted <- threads.insert(thread(news, now, "題名", T), "BBS_ID=1")
      duplicated <- threads.insert(thread(news, now, "別", T), "")
      updated <- threads.updatePosted(news, now, 3, 10, 2, T + 5)
      stale <- threads.updatePosted(news, now, 2, 9, 1, T + 4)
      found <- threads.find(news, now)
      settings <- threads.findSettings(news, now)
      _ <- threads.updateSettings(news, now, "BBS_ID=2")
      changed <- threads.findSettings(news, now)
    } yield {
      assertEquals((inserted, duplicated, updated, stale), (true, false, true, false))
      assertEquals(found, Some(thread(news, now, "題名", T + 5).copy(resnum = 3, pv = 10, ccu = 2)))
      assertEquals(settings, Some(ThreadSettings("BBS_TITLE=ニュース速報", "BBS_ID=1", "題名", ThreadStatus.Active)))
      assertEquals(changed.map(_.threadSettingTxt), Some("BBS_ID=2"))
    }
  }

  test("一覧は板・全板・カテゴリ・勢い・語句で引け、削除したスレッドを含まない") {
    val old = key(T / 1000 - 90000)
    for {
      (_, threads) <- catalogs()
      _ <- threads.insert(thread(news, old, "古いスレ", T - 1000), "")
      _ <- threads.insert(thread(news, now, "新しいスレ #tag", T), "")
      _ <- threads.insert(thread(live, now, "実況スレ", T + 1000), "")
      _ <- threads.updatePosted(news, old, 1000, 0, 0, T - 1000)
      byBoard <- threads.findByBoard(news, 10)
      recent <- threads.findRecent(T + 1000, 10)
      byCategory <- threads.findByCategory(1, T + 9999, 10)
      trending <- threads.findTrending(T - 9999, T + 3600000, 1)
      searched <- threads.search("#tag", T + 9999, 10)
      deleted <- threads.updateStatus(news, now, ThreadStatus.Deleted)
      rest <- threads.findByBoard(news, 10)
    } yield {
      assertEquals(byBoard.map(_.threadKey), Vector(now, old))
      assertEquals(recent.map(_.boardId), Vector(news, news))
      assertEquals(byCategory.map(_.threadKey), Vector(now, old))
      assertEquals(trending.map(_.threadKey), Vector(old))
      assertEquals(searched.map(_.subject), Vector("新しいスレ #tag"))
      assert(deleted)
      assertEquals(rest.map(_.threadKey), Vector(old))
    }
  }

  test("スレ立て規制の判定では、9桁の旧キーを古いスレッドとして扱う") {
    val ancient = key(999999999L)
    val since = key(T / 1000 - 3600)
    for {
      (_, threads) <- catalogs()
      none <- threads.findLatestKey(news)
      _ <- threads.insert(thread(news, ancient, "2001年のスレ", T).copy(createrId = Some("ID:a")), "")
      _ <- threads.insert(thread(news, now, "題名", T).copy(createrId = Some("ID:a")), "")
      latest <- threads.findLatestKey(news)
      same <- threads.existsSubject(news, "題名", since)
      past <- threads.existsSubject(news, "2001年のスレ", since)
      count <- threads.countCreated(news, since, Some("ID:a"))
      others <- threads.countCreated(news, since, None)
    } yield {
      assertEquals(none, None)
      assertEquals(latest, Some(now))
      assertEquals((same, past), (true, false))
      assertEquals(count, ThreadCreationCount(1, 1))
      assertEquals(others, ThreadCreationCount(1, 0))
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
    Option.when(resNo == 1)("題名"),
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
    val posts = new RecentPostRepository(SqliteTestKit.migratedD1("logging"))
    for {
      _ <- posts.insert(recent(1, T, "a", Some("ip1"), "h1"))
      _ <- posts.insert(recent(1, T, "b", None, "h9"))
      _ <- posts.insert(recent(2, T + 1000, "b", Some("ip1"), "h2"))
      _ <- posts.insert(recent(3, T + 2000, "a", None, "h1"))
      latest <- posts.findLatest(2)
      count <- posts.countRecent(T - 1, 200, Some("a"), Some("ip1"), Some("h1"))
      unknown <- posts.countRecent(T - 1, 200, None, None, None)
      copied <- posts.findLastCopy("h1", 1, T + 3000)
      otherLevel <- posts.findLastCopy("h1", 2, T + 3000)
      expired <- posts.findLastCopy("h1", 1, T + 86400000L + 2000)
      removed <- posts.deleteOld(T + 7200000, 2)
      kept <- posts.findLatest(10)
      purged <- posts.deleteExpired(T + 86400000L * 90)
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

  test("規制ログは別リストの期限内の件数と、拒否した回数を数えられる") {
    val logs = new RegulationLogRepository(SqliteTestKit.migratedD1("logging"))
    val log = RegulationLog(
      "r1",
      "continuous",
      isEnforced = true,
      news,
      Some(now),
      Some("a"),
      None,
      Some(1L),
      Some("13"),
      None,
      Some(T + 100),
      T,
      T + 1000
    )
    for {
      _ <- logs.insert(log)
      _ <- logs.insert(log)
      _ <- logs.insert(log.copy(id = "r2", region = Some("27")))
      _ <- logs.insert(log.copy(id = "r3", isEnforced = false, countedUntil = None))
      latest <- logs.findLatest(1, 1)
      counts <- logs.countActive(T, Some(1L), Some("13"), None)
      over <- logs.countActive(T + 100, Some(1L), Some("13"), None)
      rules <- logs.countByRule("a", T - 1)
      removed <- logs.deleteExpired(T + 1000, 2)
    } yield {
      assertEquals(latest, Vector(log.copy(id = "r2", region = Some("27"))))
      assertEquals(counts, RegulationCount(1, 2, 1, 0))
      assertEquals(over, RegulationCount(0, 0, 0, 0))
      assertEquals(rules, Vector(RegulationRuleCount("continuous", 2)))
      assertEquals(removed, 2)
    }
  }
}
