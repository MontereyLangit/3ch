package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BoardId, ThreadKey}
import io._3ch.common.domain.posting.ThreadWriteRejection

/**
  * スレッドの状態
  *
  * @param code 保存する値
  */
enum ThreadStatus(val code: String) {

  /** 書き込める */
  case Active extends ThreadStatus("active")

  /** スレスト。閲覧だけできる */
  case Stopped extends ThreadStatus("stopped")

  /** 削除済み。一覧にも出さない */
  case Deleted extends ThreadStatus("deleted")
}

/**
  * スレッド一覧の1行
  *
  * 本文の正本はThread DOにあり、一覧・検索・スレ立て規制用の写しを表す
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param subject スレッドタイトル
  * @param createrId スレッドタイトルの後ろに付く作成者ID
  * @param resnum レス数
  * @param pv 最後の書き込み時点のPV数
  * @param ccu 最後の書き込み時点の同時接続数
  * @param status 状態
  * @param lastPostedAt 最終書き込み時刻（Unixミリ秒）
  */
final case class Thread(
    boardId: BoardId,
    threadKey: ThreadKey,
    subject: String,
    createrId: Option[String],
    resnum: Int,
    pv: Int,
    ccu: Int,
    status: ThreadStatus,
    lastPostedAt: Long
)

object Thread {

  /** 板のスレッド一覧に載せるスレッドの数 */
  val listLimit: Int = 1000

  /**
    * 板のスレッド一覧に1スレッドの変更を反映します
    *
    * 最終書き込みの新しい順に並べ、上限を超えた分と削除済みのスレッドを除く
    * レス数が一覧より少ない変更は、遅れて届いた古い内容とみなして反映しない
    *
    * @param threads 現在の一覧
    * @param changed 変更後のスレッド
    * @param limit 一覧に残すスレッド数
    * @return 変更後の一覧
    */
  def updateList(threads: Vector[Thread], changed: Thread, limit: Int): Vector[Thread] = {
    val (same, others) = threads.partition(_.threadKey == changed.threadKey)
    if (same.exists(_.resnum > changed.resnum)) threads
    else {
      val updated = if (changed.status == ThreadStatus.Deleted) others else changed +: others
      updated.sortBy(-_.lastPostedAt).take(limit)
    }
  }
}

/**
  * 板設定とスレッド設定の組
  *
  * @param boardSettingTxt 板のSETTING.TXTの本文
  * @param threadSettingTxt 設定コマンドによるスレッド設定
  * @param subject スレッドタイトル
  * @param status スレッドの状態
  */
final case class ThreadSettings(boardSettingTxt: String, threadSettingTxt: String, subject: String, status: ThreadStatus)

/**
  * 直近のスレ立て数
  *
  * @param total 板全体のスレ立て数
  * @param own 同じ作成者IDのスレ立て数
  */
final case class ThreadCreationCount(total: Int, own: Int)

/**
  * Thread DOが持つスレッドの付帯情報
  *
  * @param pvCount PV数
  * @param status 状態
  */
final case class ThreadMeta(pvCount: Int, status: ThreadStatus) {

  /**
    * レスを追記できない理由を判定します
    *
    * @param resNo 次のレス番号
    * @param creating スレ立てによる書き込みか
    * @return 追記できない理由
    */
  def writeRejection(resNo: Int, creating: Boolean): Option[ThreadWriteRejection] =
    if (status != ThreadStatus.Active) Some(ThreadWriteRejection.Unavailable)
    else if (creating && resNo > 1) Some(ThreadWriteRejection.DuplicateKey)
    else if (!creating && resNo == 1) Some(ThreadWriteRejection.Missing)
    else None
}
