package io._3ch.ch3.external.cloudflare

import scala.scalajs.js

/**
  * D1データベース
  */
@js.native
trait D1Database extends js.Object {
  def prepare(query: String): D1PreparedStatement = js.native

  /**
    * 複数の文を1つのトランザクションで順に実行します
    *
    * 1つでも失敗すると全体をロールバックする
    *
    * @param statements 実行する文
    * @return Promise(文ごとの結果)
    */
  def batch(statements: js.Array[D1PreparedStatement]): js.Promise[js.Array[D1Result]] = js.native
}

/**
  * D1の準備済みの文
  */
@js.native
trait D1PreparedStatement extends js.Object {
  def bind(values: js.Any*): D1PreparedStatement = js.native
  def all(): js.Promise[D1Result] = js.native
}

/**
  * D1の実行結果
  */
@js.native
trait D1Result extends js.Object {

  /** 結果の行 */
  val results: js.Array[js.Dictionary[js.Any]] = js.native

  /** 実行の統計 */
  val meta: D1Meta = js.native
}

/**
  * D1の実行の統計
  */
@js.native
trait D1Meta extends js.Object {

  /** 変更した行数 */
  val changes: Int = js.native
}

/**
  * Durable ObjectのSQLiteストレージ
  */
@js.native
trait SqlStorage extends js.Object {

  /**
    * SQLを実行します
    *
    * 値を渡さないときは、`;` で区切った複数の文を渡せる
    *
    * @param query SQL
    * @param bindings プレースホルダに渡す値
    * @return 結果のカーソル
    */
  def exec(query: String, bindings: js.Any*): SqlStorageCursor = js.native
}

/**
  * SqlStorageの実行結果
  */
@js.native
trait SqlStorageCursor extends js.Object {
  def toArray(): js.Array[js.Dictionary[js.Any]] = js.native
}

/** `ThreadV2DurableObject.append` の結果 */
trait ThreadAppendResult extends js.Object {

  /**
    * 確定したレス番号
    *
    * 条件と状態が違い、追記しなかったら undefined
    */
  val resNo: js.UndefOr[Int]

  /** 同じObject IDのレスが保存済みで、resNoがそのレス番号か */
  val stored: Boolean

  /** 追記前のスレッドの状態の行 */
  val state: js.Dictionary[js.Any]
}

/** Board DO が持つスレッド一覧のキャッシュ */
trait CachedThreads extends js.Object {

  /**
    * スレッドの行
    *
    * まだ受け取っていなければ undefined
    */
  val threads: js.UndefOr[js.Array[js.Dictionary[js.Any]]]

  /**
    * 一覧の版
    *
    * 変更のたびに変わる
    */
  val revision: Int

  /** 一覧が最後に変わった時刻（Unixミリ秒） */
  val changedAt: Double
}

/**
  * Board DO に確保した投稿枠
  */
trait ReservedPost extends js.Object {

  /** 投稿枠のID */
  val id: Double

  /** 先に確保された投稿枠の投稿者の行 */
  val earlier: js.Array[js.Dictionary[js.Any]]
}
