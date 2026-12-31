package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.ThreadTatesugiMatch

/**
  * 新DBのスレ立て履歴を使う板別規制
  */
object BoardCreationPolicy {

  /**
    * スレ立ての拒否理由
    *
    * 同名スレ、本人の連続作成、広域規制の順に優先
    */
  enum Rejection {
    case DuplicateTitle, Junban, Tatesugi
  }

  /**
    * スレ立て時のみ規制の優先順位を解決します
    *
    * 通常レスはNone
    *
    * @param creating スレ立てか
    * @param duplicateTitle 板内に対象期間内の同名スレがあるか
    * @param recentOwner JUNBANの件数・期間内に同じ内部アカウントの作成記録があるか
    * @param recentGroup TATESUGIの件数内で一致した項目（無効ならNone）
    * @param asnOnly 地域を問わずASNだけで判定する指定回線か
    * @return 該当する拒否理由
    */
  def check(
      creating: Boolean,
      duplicateTitle: Boolean,
      recentOwner: Boolean,
      recentGroup: Option[ThreadTatesugiMatch],
      asnOnly: Boolean
  ): Option[Rejection] =
    if (!creating) None
    else if (duplicateTitle) Some(Rejection.DuplicateTitle)
    else if (recentOwner) Some(Rejection.Junban)
    else {
      val matched = recentGroup.exists(group => group.byDevice || (if (asnOnly) group.byAsn else group.byIspRange))
      Option.when(matched)(Rejection.Tatesugi)
    }
}
