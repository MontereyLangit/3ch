package io._3ch.ch3.service

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.ch3.model.entity.{Board, Thread, ThreadList, ThreadStatus}
import io._3ch.ch3.model.posting.GlobalThread
import io._3ch.ch3.common.model.{BbsSettings, BbsSubject, BbsSubjects, BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 板の設定とスレッド一覧の取得サービス
  */
object BoardService {

  /**
    * 依存関係
    *
    * @param findBoard 板の取得
    * @param listThreads スレッド一覧の取得
    * @param listKeys 指定した状態のスレッドキーの取得
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      findBoard: BoardId => Future[Option[Board]],
      listThreads: BoardId => Future[ThreadList],
      listKeys: (BoardId, ThreadStatus) => Future[Vector[ThreadKey]],
      nowMillis: () => Double
  )

  /**
    * 板のスレッド一覧
    *
    * @param subjects スレッド一覧
    * @param changedAt 最後に変わった時刻（Unixミリ秒）
    */
  final case class Listing(subjects: BbsSubjects, changedAt: Long)

  /**
    * 板を取得します
    *
    * 登録されていない板は、既定の設定の板として扱う
    *
    * @param deps 依存関係
    * @return 板IDから板へのKleisli射
    */
  def board(deps: Dependencies): Kleisli[Future, BoardId, Board] =
    Kleisli(id => deps.findBoard(id).map(_.getOrElse(Board.initial(id, deps.nowMillis().toLong))))

  /**
    * 板に立ったスレッドの一覧を取得します
    *
    * @param deps 依存関係
    * @return 板IDからスレッド一覧へのKleisli射
    */
  def subjects(deps: Dependencies): Kleisli[Future, BoardId, Listing] = Kleisli { id =>
    (deps.listThreads(id), deps.findBoard(id)).mapN { (list, found) =>
      val settings = found.fold(Board.initial(id, 0).settingTxt)(_.settingTxt)
      val subjects = listed(list.threads, settings).toList.flatMap(thread =>
        BbsSubject.create(thread.threadKey, thread.displayTitle, thread.resnum).toOption
      )
      // 板設定の件数の上限でも一覧が変わる
      Listing(BbsSubjects(subjects), math.max(list.changedAt, found.fold(0L)(_.updatedAt)))
    }
  }

  /**
    * 全板共通スレッドを先頭に加えたスレッド一覧を取得します
    *
    * @param deps 依存関係
    * @return 板IDからスレッド一覧へのKleisli射
    */
  def mergedSubjects(deps: Dependencies): Kleisli[Future, BoardId, Listing] = Kleisli { id =>
    val own = subjects(deps).run(id)
    val global = BoardId.create(GlobalThread.board).fold(
      message => Future.failed(new IllegalStateException(message)),
      globalBoard => if (id == globalBoard) own else subjects(deps).run(globalBoard)
    )
    (own, global).mapN { (ownList, globalList) =>
      val ownSubjects = if (id.value == GlobalThread.board) BbsSubjects(Nil) else ownList.subjects
      Listing(GlobalThread.mergeSubject(globalList.subjects, ownSubjects), math.max(ownList.changedAt, globalList.changedAt))
    }
  }

  /**
    * 板のスレッドのうち、指定した状態のもののキーを取得します
    *
    * @param deps 依存関係
    * @return 板IDと状態からスレッドキーへのKleisli射
    */
  def threadKeys(deps: Dependencies): Kleisli[Future, (BoardId, ThreadStatus), Vector[ThreadKey]] = Kleisli(deps.listKeys.tupled)

  /**
    * スレッドをBBS_MAX_MENU_THREADの件数までに絞ります
    *
    * 負数は末尾から除く件数として扱い、数値でなければ絞らない
    *
    * @param threads スレッド
    * @param settings 板設定
    * @return 絞ったスレッド
    */
  private def listed(threads: Vector[Thread], settings: BbsSettings): Vector[Thread] = {
    val limit = settings.int("BBS_MAX_MENU_THREAD", "700")
    if (threads.length > limit) {
      if (limit < 0) threads.dropRight(-limit.toInt) else threads.take(limit.toInt)
    } else threads
  }
}
