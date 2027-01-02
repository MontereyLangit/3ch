package io._3ch.ch3.common.model.federation

import io._3ch.ch3.common.model.BbsSettings

/**
  * 外部サーバとの連合の範囲（THREADIVERSE）
  *
  * @param code 設定値
  */
enum Threadiverse(val code: String) {

  /** 連合しない */
  case Off extends Threadiverse("off")

  /** スレッド以外の投稿も含めて連合する */
  case Federated extends Threadiverse("federated")

  /** スレッドと、その返信だけを連合する */
  case ThreadOnly extends Threadiverse("thread_only")

  /** 外部からの投稿だけを受け付ける */
  case InboxOnly extends Threadiverse("inbox_only")

  /** こちらの投稿だけを配送する */
  case OutboxOnly extends Threadiverse("outbox_only")

  /**
    * 外部からの投稿を受け付けるかを判定します
    *
    * @return 受け付けるか
    */
  def receives: Boolean = this match {
    case Federated | ThreadOnly | InboxOnly => true
    case Off | OutboxOnly                   => false
  }

  /**
    * こちらの投稿を配送するかを判定します
    *
    * @return 配送するか
    */
  def delivers: Boolean = this match {
    case Federated | ThreadOnly | OutboxOnly => true
    case Off | InboxOnly                     => false
  }
}

/**
  * 連合の設定の読み取り
  */
object Threadiverse {

  /** 連合の範囲の設定名 */
  val SettingName = "THREADIVERSE"

  /** 名無しの投稿を連合するかの設定名 */
  val AnonymousSettingName = "THREADIVERSE_774_POST"

  /**
    * 連合の範囲を読み取ります
    *
    * 設定が無ければfederated、空か不正な値ならoff
    *
    * @param settings スレ設定で上書きした板設定
    * @return 連合の範囲
    */
  def from(settings: BbsSettings): Threadiverse =
    settings.get(SettingName).fold(Federated)(value => values.find(_.code == value).getOrElse(Off))

  /**
    * 名無しの投稿を、板の匿名Actorの代理投稿として配送してよいかを読み取ります
    *
    * @param settings スレ設定で上書きした板設定
    * @return 配送してよいか
    */
  def allowsAnonymous(settings: BbsSettings): Boolean = settings.get(AnonymousSettingName).contains("allowed")
}
