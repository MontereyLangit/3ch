package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.common.model.BoardId
import io._3ch.common.model.identity.IdPeriod

import scala.concurrent.Future

/**
  * IDと識別子に使うソルトのリポジトリ
  *
  * 板のDurable Objectに置く
  */
object PosterSaltRepository {

  /**
    * 板の期間ごとのソルトを取得します
    *
    * まだ無ければ生成して保存する
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param period IDが変わらない期間
    * @param today 今日の日の番号
    * @return ソルト
    */
  def resolve(env: WorkerEnv)(board: BoardId, period: IdPeriod, today: Long): Future[String] =
    env.BOARD_DO.get(env.BOARD_DO.idFromName(board.value))
      .resolvePosterSalt(period.days, period.endDay.toDouble, today.toDouble).toFuture
}
