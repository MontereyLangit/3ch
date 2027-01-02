package io._3ch.ch3.model.posting

/** 認証済みの投稿者。`accountKey` は移行しても変わらない内部 ID、`displayId` は表示するユーザー ID */
final case class PostingUser(accountKey: String, displayId: String)

object PostingUser {

  /**
    * アカウント公開投稿（!id）で、日付の後に出すIDを返します
    *
    * @param user 認証した投稿者
    * @param showId ユーザー名の公開（!id）を指定したか
    * @param cap キャップを付けた投稿か
    * @return ID:@ユーザー名（未認証、キャップ、指定なしならNone）
    */
  def publicId(user: Option[PostingUser], showId: Boolean, cap: Boolean): Option[String] =
    user.filter(_ => showId && !cap).map(poster => s"ID:@${escape(poster.displayId)}")

  private def escape(value: String): String =
    value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}
