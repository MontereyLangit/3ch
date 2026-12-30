package io._3ch.bbs.model.posting.moderation

import io._3ch.common.model.{BoardId, ThreadKey}

/**
  * 管理画面からのスレッド操作
  */
enum ThreadModeration {

  /** 本文と投稿者情報を残して、一覧とdatから外す */
  case Delete

  /** 書き込みを止める */
  case Stop

  /** 停止を解除する */
  case Resume

  /**
    * レスを書き換える
    *
    * @param number レス番号
    * @param name エスケープ済みの名前欄
    * @param mail エスケープ済みのメール欄
    * @param message エスケープ済みの本文
    */
  case EditPost(number: Int, name: String, mail: String, message: String)

  /**
    * レスをあぼーんする
    *
    * @param number レス番号
    */
  case DeletePost(number: Int)

  /**
    * 別の板またはスレッドキーへ移す
    *
    * @param board 移動先の板ID
    * @param key 移動先のスレッドキー
    */
  case Move(board: BoardId, key: ThreadKey)
}

/**
  * スレッド操作を受け付けない理由
  */
enum ThreadModerationError {

  /** スレッドが無い */
  case ThreadMissing

  /** レス番号のレスが無い */
  case PostMissing

  /** 移動元と移動先が同じ */
  case SameThread

  /** 移動先のスレッドキーが使用済み */
  case TargetUsed

  /** 削除または移動済みのスレッドは移動できない */
  case AlreadyRemoved
}
