package io._3ch.bbs.service.posting.ports

import io._3ch.bbs.model.posting.{PostingContext, PostingError, PostingUser}
import io._3ch.common.model.BbsSettings
import scala.concurrent.Future

/**
  * 投稿の認証結果
  */
enum Admission {

  /**
    * 投稿を受け付ける
    *
    * @param context 認証を反映した状態
    * @param user 認証した投稿者
    */
  case Allowed(context: PostingContext, user: Option[PostingUser])

  /**
    * 投稿を拒否する
    *
    * @param error 拒否理由
    * @param context 拒否した時点の状態
    */
  case Denied(error: PostingError, context: PostingContext)

  /**
    * 投稿の確認を求める
    *
    * @param proof 確認署名（クライアントに返すのはこの値だけ）
    */
  case Confirm(proof: String)
}

/**
  * 投稿者の認証
  *
  * 投稿先を解決した後に呼ぶこと
  * 資格情報は投稿データに含めない
  */
trait PostingUserSource {

  /**
    * 投稿してよいかを認証します
    *
    * @param context 投稿処理の途中の状態
    * @param board 板設定
    * @param token メール欄で指定した専ブラトークン
    * @param proof 投稿の確認で返された確認署名
    * @return 認証結果
    */
  def admit(context: PostingContext, board: BbsSettings, token: Option[String], proof: String): Future[Admission]
}
