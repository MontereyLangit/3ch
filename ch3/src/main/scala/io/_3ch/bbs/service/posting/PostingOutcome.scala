package io._3ch.bbs.service.posting

import io._3ch.bbs.model.posting.{PostingContext, PostingError}

/** 投稿処理の結果。context は最後の状態（スレキーは context.form.key、レス番号は context.number）、headers は応答に足すヘッダ */
enum PostingOutcome {
  def context: PostingContext
  def headers: Seq[(String, String)]

  case Confirmation(proof: String, context: PostingContext, headers: Seq[(String, String)])
  case Posted(context: PostingContext, headers: Seq[(String, String)])
  case Rejected(error: PostingError, context: PostingContext, headers: Seq[(String, String)])

  /** 書けたように見せて捨てた（連投規制のコピペ吸い込み）。context.number は採番する予定だった番号 */
  case Swallowed(context: PostingContext, headers: Seq[(String, String)])
}
