package io._3ch.ch3.service

import cats.data.Kleisli
import io._3ch.ch3.model.entity.ThreadStatus
import io._3ch.ch3.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 過去ログ目次とヘッドラインの取得サービス
  */
object ArchiveListService {

  /**
    * 依存関係
    *
    * @param findIndex 過去ログ目次の取得
    * @param findHeadline headline.txtの取得
    * @param listKeys 指定した状態のスレッドキーの取得
    */
  final case class Dependencies(
      findIndex: ArchiveIndexFile => Future[Option[StoredIndex]],
      findHeadline: () => Future[Option[StoredIndex]],
      listKeys: (BoardId, ThreadStatus) => Future[Vector[ThreadKey]]
  )

  /**
    * 公開する一覧
    *
    * @param text 1件1行の本文
    * @param updatedAt 最終更新時刻（UNIX秒。目次にない場合はNone）
    */
  final case class Listing(text: String, updatedAt: Option[Long])

  /**
    * スレッドキーの上4桁に対応する過去ログの一覧を取得します
    *
    * 削除済みのスレッドと形式の不正な行は除外
    * 目次がない場合はNone
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーの上4桁から一覧へのKleisli射
    */
  def listThreads(deps: Dependencies): Kleisli[Future, (String, String), Option[Listing]] = Kleisli { (bbs, band) =>
    for {
      removed <- removedKeys(deps, bbs, ThreadStatus.Deleted)
      index <- deps.findIndex(ArchiveIndexFile.ThreadIndex(bbs, band))
    } yield index.map(listing(_, 6)(row => row(0).matches("[0-9]{10}") && !removed.contains(row(0))))
  }

  /**
    * 過去ログがあるスレッドキーの上4桁の一覧を取得します
    *
    * 形式の不正な行は除外
    * 目次がない場合はNone
    *
    * @param deps 依存関係
    * @return 板IDから一覧へのKleisli射
    */
  def listBands(deps: Dependencies): Kleisli[Future, String, Option[Listing]] = Kleisli { bbs =>
    deps.findIndex(ArchiveIndexFile.BandList(bbs))
      .map(_.map(listing(_, 2)(row => row(0).matches("[0-9]{4}") && row(1).matches("[0-9]{10}"))))
  }

  /**
    * 全板のヘッドラインを取得します
    *
    * 停止・削除済みのスレッドと形式の不正な行は除外
    * headline.txtがない場合はNone
    *
    * @param deps 依存関係
    * @return ヘッドライン
    */
  def listHeadline(deps: Dependencies): Future[Option[Listing]] = deps.findHeadline().flatMap {
    case None        => Future.successful(None)
    case Some(index) =>
      def isValid(row: Vector[String]): Boolean = row.sizeIs >= 5 && row(0).matches("[a-zA-Z0-9\\-_]+") && row(1).nonEmpty
      val boards = index.rows.filter(isValid).map(row => row(0)).distinct
      Future.traverse(boards)(bbs => removedKeys(deps, bbs, ThreadStatus.Stopped, ThreadStatus.Deleted).map(bbs -> _)).map { found =>
        val removed = found.toMap
        Some(listing(index, 5)(row => isValid(row) && !removed.get(row(0)).exists(_.contains(row(3)))))
      }
  }

  private def listing(index: StoredIndex, width: Int)(accepts: Vector[String] => Boolean): Listing = Listing(
    index.rows.filter(row => row.sizeIs >= width && accepts(row)).map(_.take(width).mkString("<>") + "\n").mkString,
    index.updatedAt
  )

  private def removedKeys(deps: Dependencies, bbs: String, statuses: ThreadStatus*): Future[Set[String]] = BoardId.create(bbs).fold(
    _ => Future.successful(Set.empty),
    board => Future.traverse(statuses)(deps.listKeys(board, _)).map(_.flatten.map(_.value.toString).toSet)
  )
}
