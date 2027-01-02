package io._3ch.ch3.service

import io._3ch.ch3.model.entity.{BoardMenuEntry, Thread, ThreadStatus}
import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class MenuServiceSuite extends FunSuite {
  private val now = 1800000000000d
  private def board(id: String): BoardId = BoardId.create(id).toOption.get
  private def thread(id: String, key: Int): Thread = Thread(
    board(id),
    ThreadKey.parse(key.toString).toOption.get,
    ThreadTitle.create("題名").toOption.get,
    None,
    1,
    0,
    0,
    ThreadStatus.Active,
    now.toLong
  )

  test("右サイドバーは直近1日の勢いを使い、板一覧に載せていない板のスレを除いて10件まで返す") {
    val threads = thread("hidden", 1799999999) +: (1 to 12).toVector.map(n => thread("news", 1799990000 + n))
    var periods = Vector.empty[(Long, Long)]
    MenuService.sidebar(MenuService.Dependencies(
      listMenu = () => Future.successful(Vector(BoardMenuEntry(1, "ニュース", board("news"), "速報"))),
      listTrending = (since, until, _) => {
        periods = periods :+ (since, until)
        Future.successful(threads.reverse)
      },
      listRecent = (_, _) => Future.successful(threads),
      nowMillis = () => now
    )).map { sidebar =>
      assertEquals(periods, Vector((now.toLong - 86400000L, now.toLong)))
      assertEquals(sidebar.recent, threads.slice(1, 11))
      assertEquals(sidebar.trending, threads.reverse.take(10))
    }
  }
}
