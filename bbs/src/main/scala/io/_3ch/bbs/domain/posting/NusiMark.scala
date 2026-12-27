package io._3ch.bbs.domain.posting

/** 名前欄に ` </b>(主)<b>` を付けるかどうかの判定（docs/トリップ・ID廃止とスレ主表示.md §2.4） */
object NusiMark {
  val suffix: String = " </b>(主)<b>"

  /** キャップ、!no、板とスレの BBS_DISABLE_NUSI のどれにも当たらず、スレ立て (>>1) かスレ主のアカウントの投稿に付ける */
  def applies(
      cap: Boolean,
      noNusi: Boolean,
      boardDisabled: Boolean,
      threadDisabled: Boolean,
      creating: Boolean,
      owner: Option[ThreadOwner],
      accountHash: String
  ): Boolean =
    !cap && !noNusi && !boardDisabled && !threadDisabled && (creating || owner.exists(_.ownedBy(accountHash)))
}
