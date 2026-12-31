package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.AccountStatus

/**
  * アクセス規制、アカウント停止、期限付きの焼規制の判定
  */
object PostingAccess {

  /**
    * 投稿を拒否する理由
    */
  enum Rejection {
    case AccessDenied, InactiveAccount, Burned
  }

  /**
    * 板と回線の規制を先に調べ、停止・削除、期限付きの焼規制の順で判定します
    *
    * 焼規制は解除時刻になった時点で失効する
    *
    * @param denied アクセス規制に該当するか
    * @param status 解決済みのアカウント状態（未登録の専ブラはNone）
    * @param burnedUntil 該当する焼規制の解除時刻（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return 最優先の拒否理由
    */
  def check(denied: Boolean, status: Option[AccountStatus], burnedUntil: Iterable[Long], now: Long): Option[Rejection] =
    if (denied) Some(Rejection.AccessDenied)
    else if (status.exists(_ != AccountStatus.Active)) Some(Rejection.InactiveAccount)
    else Option.when(burnedUntil.exists(_ > now))(Rejection.Burned)
}
