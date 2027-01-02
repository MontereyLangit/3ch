package io._3ch.bbsclient.model.thread

import io._3ch.ch3.common.model.{BbsSubject, BoardId, FeedTab, SubjectText}

/**
  * スレ一覧の検索と並べ替え
  */
private[bbsclient] object SubjectList {

  /**
    * 全板共通スレかを判定します
    *
    * @param thread スレ情報
    * @return 全板共通スレの場合はtrue
    */
  def isCommon(thread: BbsSubject): Boolean = {
    val key = thread.key.value.toString
    key.startsWith("900") || key.startsWith("924")
  }

  /**
    * スレの勢いを返します
    *
    * @param thread スレ情報
    * @param now 現在時刻（Unixミリ秒）
    * @return 1日あたりのレス数（全板共通スレは0）
    */
  def speed(thread: BbsSubject, now: Double): Double =
    if isCommon(thread) then 0.0 else thread.resNum / math.max(1.0 / 24, (now / 1000 - thread.key.value) / 86400)

  /**
    * 板IDとスレキーをスラッシュでつないだ文字列を返します
    *
    * @param bbs 表示中の板ID
    * @param thread スレ情報
    * @return 全板共通スレの板IDを924に統一したキー
    */
  def rowKey(bbs: BoardId, thread: BbsSubject): String = s"${if isCommon(thread) then "924" else bbs.value}/${thread.key.value}"

  /**
    * タイトルで検索します
    *
    * 大文字と小文字は区別しない
    *
    * @param threads スレ一覧
    * @param query 検索語
    * @return 検索語を含むスレ
    */
  def search(threads: List[BbsSubject], query: String): List[BbsSubject] = {
    val word = query.toLowerCase
    threads.filter(thread => SubjectText.decode(thread.title.value).toLowerCase.contains(word))
  }

  /**
    * 指定した順に並べ替えます
    *
    * 同順位は元の順を保つ
    *
    * @param threads スレ一覧
    * @param sort 並び順（speed、res。それ以外は元の順）
    * @param now 現在時刻（Unixミリ秒）
    * @return 並べ替えたスレ一覧
    */
  def sort(threads: List[BbsSubject], sort: String, now: Double): List[BbsSubject] = sort match {
    case "res"   => threads.sortBy(thread => -thread.resNum)
    case "speed" => threads.sortBy(thread => -speed(thread, now))
    case _       => threads
  }

  /**
    * フィードのタブの順に並べ替えます
    *
    * 同順位は元の順を保つ
    *
    * @param threads スレ一覧
    * @param tab フィードのタブ
    * @param now 現在時刻（Unixミリ秒）
    * @param seen スレの既読レス数（未読の場合はNone）
    * @return 並べ替えたスレ一覧
    */
  def rank(threads: List[BbsSubject], tab: FeedTab, now: Double, seen: BbsSubject => Option[Int]): List[BbsSubject] = tab match {
    case FeedTab.Latest      => threads
    case FeedTab.Trend       => sort(threads, "speed", now)
    case FeedTab.Recommended => threads.sortBy { thread =>
        seen(thread).fold(1)(count => if count < thread.resNum then 0 else 2)
      }
  }
}
