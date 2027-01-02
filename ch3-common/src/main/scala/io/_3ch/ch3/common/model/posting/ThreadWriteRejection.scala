package io._3ch.ch3.common.model.posting

/**
  * レス追記の拒否理由
  *
  * @param code 拒否理由の識別子
  */
enum ThreadWriteRejection(val code: String) {

  /**
    * 停止済み、または削除・移動済み
    */
  case Unavailable extends ThreadWriteRejection("thread-write:unavailable")

  /**
    * スレ立てで同じスレッドキーのスレがある
    */
  case DuplicateKey extends ThreadWriteRejection("thread-write:duplicate-key")

  /**
    * 返信先のスレが無い
    */
  case Missing extends ThreadWriteRejection("thread-write:missing")
}
