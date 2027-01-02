package io._3ch.ch3.service.posting

import io._3ch.ch3.model.federation.LocalPost
import io._3ch.ch3.model.posting.{ThreadPosting, ThreadSnapshot, ThreadWriteResult}
import io._3ch.ch3.service.posting.ports.{ArchiveIndexStore, CapStore, Clock, Hasher, PostRateLog, PostingUserSource, Random, RuleStore}
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey}

import scala.concurrent.Future

/**
  * 投稿処理で使う外部の読み書き、時計、乱数、記録先
  *
  * @param boardSettings 板設定の取得（登録されていない板は既定の設定）
  * @param findThread スレッドの取得（スレッドが無いか削除済みならNone）
  * @param changeSettings 設定が変わっていない場合だけスレ設定を変更
  * @param appendToFirstPost >>1の本文の末尾への追記
  * @param stopThread スレッドの停止（trueなら停止、falseなら停止の解除）
  * @param writeThread スレッドへの書き込み
  * @param publish 外部サーバへの投稿の配送（失敗しても投稿は失敗にしない）
  * @param rules 規制ルールの読み込み先
  * @param caps キャップの照合先
  * @param archive 過去ログ目次の読み書き先
  * @param users 投稿者の認証
  * @param generatedSalt saltが未設定のときに使う、年月（yyyy-MM）ごとのソルトの取得
  * @param hasher ハッシュ
  * @param clock 時計
  * @param random 乱数
  * @param rateLog 連投規制の試行モードの判定の記録先
  */
final case class PostingPorts(
    boardSettings: BoardId => Future[BbsSettings],
    findThread: (BoardId, ThreadKey) => Future[Option[ThreadSnapshot]],
    changeSettings: (BoardId, ThreadKey, BbsSettings, BbsSettings) => Future[Boolean],
    appendToFirstPost: (BoardId, ThreadKey, String) => Future[Boolean],
    stopThread: (BoardId, ThreadKey, Boolean) => Future[Unit],
    writeThread: ThreadPosting => Future[ThreadWriteResult],
    publish: LocalPost => Future[Unit],
    rules: RuleStore,
    caps: CapStore,
    archive: ArchiveIndexStore,
    users: PostingUserSource,
    generatedSalt: String => Future[String],
    hasher: Hasher,
    clock: Clock,
    random: Random,
    rateLog: PostRateLog
)
