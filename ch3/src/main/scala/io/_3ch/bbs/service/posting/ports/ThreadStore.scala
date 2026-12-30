package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.ThreadSnapshot
import io._3ch.bbs.domain.posting.{ThreadOwner, ThreadPosting, ThreadWriteResult}
import io._3ch.common.domain.{BbsSettings, BoardId}

import scala.concurrent.Future

/**
  * スレッドストア
  */
trait ThreadStore {

  /**
    * スレッド作成前に、同じスレッドキーのdatを取得します
    *
    * 旧形式のログは取り込まない
    * datがない場合は空文字列を返す
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return dat
    */
  def readDatBeforeCreation(board: BoardId, key: String): Future[String]

  /**
    * 返信先のスレッドを取得します
    *
    * 旧形式のログがある場合は取り込みを行う
    *
    * @param board 板ID
    * @param key スレッドキー
    * @return 該当スレのスナップショット(返信先dat、スレ設定、スレ主)
    */
  def readForReply(board: BoardId, key: String): Future[ThreadSnapshot]

  /**
    * datと投稿ログに1レス分を追記します
    *
    * 規制などによる拒否は戻り値で表現
    * それ以外の障害はFutureの失敗
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param datLine 追記するdatの行
    * @param logLine 追記する投稿ログの行
    * @param posting 書き込み時の判定に使う投稿情報
    * @return 追記の結果
    */
  def addRes(board: BoardId, key: String, datLine: String, logLine: String, posting: ThreadPosting): Future[ThreadWriteResult]
}
