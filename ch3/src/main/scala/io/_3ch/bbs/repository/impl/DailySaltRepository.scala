package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.common.model.BoardId

import scala.concurrent.Future

/**
  * 日替わりのソルトのリポジトリ
  *
  * 板のDurable Objectに置く
  */
object DailySaltRepository {

  /**
    * 板のその日のソルトを取得します
    *
    * まだ無ければ生成して保存する
    *
    * @param env Workersの実行環境
    * @param board 板ID
    * @param day 日本時間の日の番号
    * @return ソルト
    */
  def resolve(env: WorkerEnv)(board: BoardId, day: Long): Future[String] =
    env.BOARD_DO.get(env.BOARD_DO.idFromName(board.value)).resolveDailySalt(day.toDouble).toFuture
}
