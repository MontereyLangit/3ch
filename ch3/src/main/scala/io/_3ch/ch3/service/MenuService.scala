package io._3ch.ch3.service

import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.ch3.model.entity.{BoardMenuEntry, Thread, ThreadCursor}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板一覧（BBSMENU）と、その右サイドバーに出すスレッドの取得サービス
  */
object MenuService {

  /** 右サイドバーに出すスレッドの件数 */
  private val SidebarThreads = 10

  /** 板一覧に載せていない板のスレッドを除く前に読む件数 */
  private val CandidateThreads = 100

  /** 勢いを比べるスレッドの期間（最終書き込みからのミリ秒） */
  private val TrendMillis = 86400000L

  /**
    * 依存関係
    *
    * @param listMenu BBSMENUに載せる板の取得（掲載順）
    * @param listTrending 指定した時刻より後に更新されたスレッドの取得（勢いの強い順）
    * @param listRecent スレッドの取得（更新の新しい順）
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      listMenu: () => Future[Vector[BoardMenuEntry]],
      listTrending: (Long, Long, Int) => Future[Vector[Thread]],
      listRecent: (Option[ThreadCursor], Int) => Future[Vector[Thread]],
      nowMillis: () => Double
  )

  /**
    * 右サイドバーに出すスレッド
    *
    * @param trending 勢いの強い順のスレッド
    * @param recent 更新の新しい順のスレッド
    */
  final case class Sidebar(trending: Vector[Thread], recent: Vector[Thread])

  /**
    * BBSMENUに載せる板を掲載順に取得します
    *
    * @param deps 依存関係
    * @return 板
    */
  def boards(deps: Dependencies): Future[Vector[BoardMenuEntry]] = deps.listMenu()

  /**
    * 板トップの左メニューに出す板と、右サイドバーに出すスレッド
    *
    * @param boards 掲載順の板
    * @param recent 更新の新しい順のスレッド
    */
  final case class Navigation(boards: Vector[BoardMenuEntry], recent: Vector[Thread])

  /**
    * 板トップのメニューに出す板とスレッドを取得します
    *
    * BBSMENUに載せていない板のスレッドは含めない
    *
    * @param deps 依存関係
    * @return 板とスレッド
    */
  def navigation(deps: Dependencies): Future[Navigation] =
    (deps.listMenu(), deps.listRecent(None, CandidateThreads)).mapN((menu, recent) => Navigation(menu, pick(menu, recent)))

  private def pick(menu: Vector[BoardMenuEntry], threads: Vector[Thread]): Vector[Thread] = {
    val listed = menu.map(_.boardId).toSet
    threads.filter(thread => listed(thread.boardId)).take(SidebarThreads)
  }

  /**
    * 右サイドバーに出すスレッドを取得します
    *
    * BBSMENUに載せていない板のスレッドは含めない
    *
    * @param deps 依存関係
    * @return スレッド
    */
  def sidebar(deps: Dependencies): Future[Sidebar] = {
    val now = deps.nowMillis().toLong
    (deps.listMenu(), deps.listTrending(now - TrendMillis, now, CandidateThreads), deps.listRecent(None, CandidateThreads))
      .mapN((menu, trending, recent) => Sidebar(pick(menu, trending), pick(menu, recent)))
  }
}
