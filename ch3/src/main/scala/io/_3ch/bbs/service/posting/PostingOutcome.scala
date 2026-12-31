package io._3ch.bbs.service.posting

import io._3ch.bbs.model.posting.{IdentityDisclosure, PostingContext, PostingError}

/**
  * 投稿処理の結果
  */
enum PostingOutcome {

  /**
    * 最後の状態を返します
    *
    * スレキーは context.form.key、レス番号は context.number
    *
    * @return 最後の状態
    */
  def context: PostingContext

  /**
    * 応答に足すヘッダを返します
    *
    * @return ヘッダの名前と値
    */
  def headers: Seq[(String, String)]

  /**
    * 投稿の確認を求める
    *
    * @param proof 確認署名
    * @param context 最後の状態
    * @param headers 応答に足すヘッダ
    */
  case Confirmation(proof: String, context: PostingContext, headers: Seq[(String, String)])

  /**
    * 地域やAS番号が表示されることの承諾を求める
    *
    * ヘッダのCookieを付けた再送で承諾とみなす
    *
    * @param disclosure 告知の内容
    * @param context 最後の状態
    * @param headers 応答に足すヘッダ
    */
  case Disclosure(disclosure: IdentityDisclosure, context: PostingContext, headers: Seq[(String, String)])

  /**
    * 書き込んだ
    *
    * @param context 最後の状態
    * @param headers 応答に足すヘッダ
    */
  case Posted(context: PostingContext, headers: Seq[(String, String)])

  /**
    * 拒否した
    *
    * @param error 拒否理由
    * @param context 最後の状態
    * @param headers 応答に足すヘッダ
    */
  case Rejected(error: PostingError, context: PostingContext, headers: Seq[(String, String)])

  /**
    * 書けたように見せて捨てた（連投規制のコピペ吸い込み）
    *
    * context.number は採番する予定だった番号
    *
    * @param context 最後の状態
    * @param headers 応答に足すヘッダ
    */
  case Swallowed(context: PostingContext, headers: Seq[(String, String)])
}
