package io._3ch.bbs.service.board

import io._3ch.bbs.service.ReaderT
import io._3ch.common.domain.{BbsSettings, BbsSubjects, BoardId}

import scala.concurrent.{ExecutionContext, Future}

/** 板トップの公開情報を取得するための依存 */
final case class BoardIndexEnv(
    settings: BoardId => Future[BbsSettings],
    headText: BoardId => Future[String],
    mergedSubjects: BoardId => Future[BbsSubjects]
)

final case class BoardIndex(settings: BbsSettings, headText: String, subjects: BbsSubjects)

object BoardIndex {

  /** 独立した読み取りをすべて開始してから、従来の順序で結果を待つ */
  def load(board: BoardId)(using ExecutionContext): ReaderT[BoardIndexEnv, BoardIndex] = ReaderT { env =>
    val settings = env.settings(board)
    val head = env.headText(board)
    val subjects = env.mergedSubjects(board)
    for {
      s <- settings
      h <- head
      threads <- subjects
    } yield BoardIndex(s, h, threads)
  }
}
