package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.domain.posting.PostingUser

import scala.concurrent.Future

/** 投稿者の認証主体。認証を有効にしていない環境で使う */
trait PostingUserSource {

  /**
    * リクエストの認証済みの利用者を取得します
    *
    * @return 利用者（未認証ならNone）
    */
  def findCurrentUser(): Future[Option[PostingUser]]
}
