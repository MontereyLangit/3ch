package io._3ch.bbs.domain.posting

import io._3ch.bbs.domain.posting.moderation.{PostRateFinding, PostRateRejection, ThreadCreationRejection}
import io._3ch.common.domain.posting.ThreadWriteRejection

/** Thread DO にレスを追記した結果 */
enum ThreadWriteResult {

  /** 書けた。number は確定したレス番号、observed は連投規制の試行モードで記録だけした判定、sage はスレを上げなかったか */
  case Written(number: Int, observed: Seq[PostRateFinding] = Nil, sage: Boolean = false)

  /** 連投規制のコピペとして扱い、書いたように見せて捨てた。number は採番する予定だった番号 */
  case Swallowed(number: Int)

  /** スレの状態で拒否された */
  case Refused(rejection: ThreadWriteRejection)

  /** 書き込む直前の判定で、スレの BBS_PHOEBE が投稿者の Lv を上回っていた。required はそのときの必要 Lv */
  case LevelRequired(required: Int)

  /** スレ立て規制で拒否された */
  case CreationLimited(rejection: ThreadCreationRejection)

  /** 連投規制で拒否された */
  case RateLimited(rejection: PostRateRejection)
}
