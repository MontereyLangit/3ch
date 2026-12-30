package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.model.posting.{PostingContext, PostingError, PostingUser}
import io._3ch.common.model.BbsSettings
import scala.concurrent.Future

/** 認証結果。確認時の署名だけをクライアントに返す */
enum Admission {
  case Allowed(context: PostingContext, user: Option[PostingUser])
  case Denied(error: PostingError, context: PostingContext)
  case Confirm(proof: String)
}

/** 投稿先の解決後に認証を行う。資格情報は投稿データに含めない */
trait PostingUserSource {
  def admit(context: PostingContext, board: BbsSettings, token: Option[String], proof: String): Future[Admission]
}
