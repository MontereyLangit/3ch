package io._3ch.bbs.model.posting

import io._3ch.common.model.BbsSettings
import io._3ch.common.model.posting.{CapHandle, PostForm}

import scala.collection.immutable.ListMap

/**
  * 投稿処理の途中の状態。段ごとに copy で埋め、拒否したときはその時点の form と identity.host をエラー画面に出す。
  * settings は板設定で、返信ならスレ設定で上書きしたもの。number はレス番号で、書き込み後は確定した番号になる。thread は返信先のスレ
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
    thread: Option[ThreadSnapshot] = None,
    sage: Boolean = false,
    ponCookie: Option[String] = None
) {

  /** スレ立てかどうか。レス番号が 1 ならスレ立て */
  def creating: Boolean = number == 1
}
