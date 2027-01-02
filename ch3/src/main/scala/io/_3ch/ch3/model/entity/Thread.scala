package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection

/**
  * スレッドの状態
  *
  * @param code 保存する値
  */
enum ThreadStatus(val code: String) {

  /** 書き込める */
  case Active extends ThreadStatus("active")

  /**
    * スレスト
    *
    * 閲覧だけできる
    */
  case Stopped extends ThreadStatus("stopped")

  /**
    * 削除済み
    *
    * 一覧にも出さない
    */
  case Deleted extends ThreadStatus("deleted")
}

/**
  * 板のスレッド一覧
  *
  * @param threads 更新の新しい順のスレッド（停止中と削除済みを除く）
  * @param changedAt 最後に変わった時刻（Unixミリ秒）
  */
final case class ThreadList(threads: Vector[Thread], changedAt: Long)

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
    subject: ThreadTitle,
    createrId: Option[String],
    resnum: Int,
    pv: Int,
    ccu: Int,
    status: ThreadStatus,
    lastPostedAt: Long
) {

  /**
    * 一覧に出すタイトルを返します
    *
    * @return 作成者IDを付けたタイトル
    */
  def displayTitle: ThreadTitle = subject.withCreator(createrId)

  /**
    * 更新の新しい順の一覧で、このスレッドの次から読むための位置を返します
    *
    * @return 一覧での位置
    */
  def cursor: ThreadCursor = ThreadCursor(lastPostedAt, boardId, threadKey)

  /**
    * スレッド一覧に載せるかを判定します
    *
    * 停止したスレッドは、一覧には載せないが閲覧はできる
    *
    * @return スレッド一覧に載せるか
    */
  def isListed: Boolean = status == ThreadStatus.Active

  /**
    * 削除済みかを判定します
    *
    * @return 削除済みかどうか
    */
  def isDeleted: Boolean = status == ThreadStatus.Deleted
}

/**
  * 更新の新しい順に並べた全板の一覧での位置
  *
  * 同じ時刻に更新されたスレッドも区別できるように、板IDとスレッドキーまで含める
  *
  * @param lastPostedAt 最終書き込み時刻（Unixミリ秒）
  * @param boardId 板ID
  * @param threadKey スレッドキー
  */
final case class ThreadCursor(lastPostedAt: Long, boardId: BoardId, threadKey: ThreadKey)

/**
  * 板設定とスレッド設定の組
  *
  * @param boardSettingTxt 板設定（SETTING.TXT）
  * @param threadSettingTxt 設定コマンドによるスレッド設定
  * @param subject スレッドタイトル
  * @param status スレッドの状態
  */
final case class ThreadSettings(boardSettingTxt: BbsSettings, threadSettingTxt: BbsSettings, subject: ThreadTitle, status: ThreadStatus)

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
final case class ThreadMeta(pvCount: Int, status: ThreadStatus)

/**
  * レスを追記できるかを決めるスレッドの状態
  *
  * @param status 状態
  * @param lastResNo 最後のレス番号（レスが無ければ0）
  */
final case class ThreadState(status: ThreadStatus, lastResNo: Int) {

  /**
    * レスを追記できない理由を判定します
    *
    * @param creating スレ立てによる書き込みか
    * @param starred 停止中でも書き込める、★の出る投稿か
    * @return 追記できない理由
    */
  def writeRejection(creating: Boolean, starred: Boolean = false): Option[ThreadWriteRejection] =
    if (status == ThreadStatus.Deleted || (status == ThreadStatus.Stopped && !starred)) Some(ThreadWriteRejection.Unavailable)
    else if (creating && lastResNo > 0) Some(ThreadWriteRejection.DuplicateKey)
    else if (!creating && lastResNo == 0) Some(ThreadWriteRejection.Missing)
    else None
}

object ThreadState {

  /** 書き込めるレス番号の上限 */
  val MaxResNo: Int = 999

  /**
    * 追記の条件にするスレッドの状態を返します
    *
    * 書き込む時点でこの状態であることを、保存先での追記の条件にする
    *
    * @param lastResNo 書き込みの判定に使った最後のレス番号（スレ立てなら0）
    * @param stopped 停止中のスレッドに書き込むか
    * @return 追記できる状態
    */
  def writable(lastResNo: Int, stopped: Boolean = false): ThreadState =
    ThreadState(if (stopped) ThreadStatus.Stopped else ThreadStatus.Active, lastResNo)
}

/**
  * スレッドへの追記の結果
  */
enum PostAppend {

  /**
    * 追記した
    *
    * @param resNo 確定したレス番号
    */
  case Appended(resNo: Int)

  /**
    * 連合から届いた同じ投稿が保存済みなので、追記しなかった
    *
    * @param resNo 保存済みのレス番号
    */
  case Stored(resNo: Int)

  /**
    * スレッドの状態が条件と違うので、追記しなかった
    *
    * @param state 追記前の状態
    */
  case Conflict(state: ThreadState)
}
