package io._3ch.bbs.domain.posting

import io._3ch.common.domain.BbsSettings
import io._3ch.common.domain.posting.{CapHandle, MailCommands, PostForm}

import scala.collection.immutable.ListMap

/**
  * 投稿処理の途中の状態。段ごとに copy で埋め、拒否したときはその時点の form と identity.host をエラー画面に出す。
  * settings は板設定で、返信ならスレ設定で上書きしたもの。number はレス番号で、書き込み後は確定した番号になる。threadOwner は呼んだときに復号する返信先のスレ主。
  * mailCommands は認証を有効にした環境でだけ読むメール欄のコマンド。
  * shikibetsu は名前欄に出した識別子、dateId は日付欄に付ける ID 欄、moderationShikibetsu は連投規制の照合にだけ使う識別子
  */
final case class PostingContext(
    form: PostForm,
    identity: PostingIdentity,
    time: String,
    unixtime: String,
    settings: BbsSettings = BbsSettings(ListMap.empty),
    number: Int = 0,
    title: String = "",
    cap: Option[CapHandle] = None,
    shikibetsu: String = "",
    dateId: Option[String] = None,
    moderationShikibetsu: String = "",
    threadOwner: () => Option[ThreadOwner] = () => None,
    sage: Boolean = false,
    ponCookie: Option[String] = None,
    capKey: Option[String] = None,
    mailCommands: MailCommands = MailCommands.empty,
    sessionCookie: Option[String] = None
) {

  /** スレ立てかどうか。レス番号が 1 ならスレ立て */
  def creating: Boolean = number == 1
}
