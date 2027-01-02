package io._3ch.ch3.model.posting

import io._3ch.ch3.common.model.BbsSettings
import io._3ch.ch3.common.model.posting.{CapHandle, PostForm}

import scala.collection.immutable.ListMap

/**
  * 投稿処理の途中の状態
  *
  * 処理が進むごとにcopyで埋める
  * 拒否したときは、その時点のformとidentity.hostをエラー画面に出す
  *
  * @param form 投稿フォームの内容
  * @param identity 投稿者の情報
  * @param time 受付時刻（Unixミリ秒）
  * @param unixtime 受付時刻（UNIX秒）
  * @param settings 板設定（返信ならスレ設定で上書きしたもの）
  * @param number レス番号（書き込み後は確定した番号）
  * @param title スレッドタイトル
  * @param cap キャップ
  * @param shikibetsu 識別子
  * @param posterId 日付の後に出すIDと末尾
  * @param createrId スレ立てならスレッドタイトルの後ろに付ける作成者ID
  * @param thread 返信先のスレ
  * @param sage スレッドを上げないかどうか
  * @param ponCookie 応答に付けるPON Cookie
  * @param auth PHOEBEの認証状態
  * @param sessionCookie 応答に付けるセッションのCookie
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
    posterId: String = "",
    createrId: Option[String] = None,
    thread: Option[ThreadSnapshot] = None,
    sage: Boolean = false,
    ponCookie: Option[String] = None,
    auth: Option[io._3ch.ch3.model.auth.AuthContext] = None,
    sessionCookie: Option[String] = None
) {

  /**
    * スレ立てかを判定します
    *
    * レス番号が1ならスレ立てとみなす
    *
    * @return 判定結果
    */
  def creating: Boolean = number == 1
}
