package io._3ch.common.model.posting

/**
  * スレにレスを追記できない理由
  *
  * @param code 拒否理由の識別子
  */
enum ThreadWriteRejection(val code: String) {

  /** 停止済み、または削除・移動済み */
  case Unavailable extends ThreadWriteRejection("thread-write:unavailable")

  /** スレ立てで同じ key のスレがある */
  case DuplicateKey extends ThreadWriteRejection("thread-write:duplicate-key")

  /** 返信でスレが無い */
  case Missing extends ThreadWriteRejection("thread-write:missing")
}
