package io._3ch.ch3.model.posting

import io._3ch.ch3.model.posting.moderation.{PostRateFinding, PostRateRejection, ThreadCreationRejection}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection

/**
  * スレッドへの書き込みの結果
  */
enum ThreadWriteResult {

  /**
    * 書き込み成功
    *
    * @param number 確定したレス番号
    * @param observed 連投規制の試行モードで記録だけした判定
    */
  case Written(number: Int, observed: Seq[PostRateFinding] = Nil)

  /**
    * コピペの吸い込み
    *
    * 書き込んだように見せて捨てる
    *
    * @param number 採番する予定だったレス番号
    */
  case Swallowed(number: Int)

  /**
    * スレの状態による拒否
    *
    * @param rejection レス追記の拒否理由
    */
  case Refused(rejection: ThreadWriteRejection)

  /**
    * レス数の上限による拒否
    */
  case Full

  /**
    * スレ立て規制による拒否
    *
    * @param rejection スレ立て規制の拒否理由
    */
  case CreationLimited(rejection: ThreadCreationRejection)

  /**
    * 連投規制による拒否
    *
    * @param rejection 連投規制の拒否理由
    */
  case RateLimited(rejection: PostRateRejection)
}
