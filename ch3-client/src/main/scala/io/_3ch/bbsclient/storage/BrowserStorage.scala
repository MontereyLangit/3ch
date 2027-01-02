package io._3ch.bbsclient.storage

import org.scalajs.dom

import scala.util.Try

/**
  * ブラウザの表示設定
  *
  * localStorageが無効な場合も読み書きの例外を呼び出し元に伝えない
  */
private[bbsclient] object BrowserStorage {

  /** スレッドを直接開く設定の保存キー */
  private val DirectThreadNavigationKey = "3ch:feed:direct"

  /**
    * スレッドを直接開くかどうかを返します
    *
    * @return 直接開く場合はtrue
    */
  def openThreadsDirectly: Boolean = read(DirectThreadNavigationKey).contains("1")

  /**
    * スレッドの開き方を保存します
    *
    * @param value 直接開く場合はtrue
    */
  def setOpenThreadsDirectly(value: Boolean): Unit = write(DirectThreadNavigationKey, if value then "1" else "0")

  /** フィードで未読のレスをすべて表示する設定の保存キー */
  private val FeedUnreadKey = "3ch:feed:unread"

  /**
    * フィードで未読のレスをすべて表示するかどうかを返します
    *
    * 未設定なら表示する
    *
    * @return 表示する場合はtrue
    */
  def showsUnread: Boolean = !read(FeedUnreadKey).contains("0")

  /**
    * フィードで未読のレスをすべて表示するかどうかを保存します
    *
    * @param value 表示する場合はtrue
    */
  def setShowsUnread(value: Boolean): Unit = write(FeedUnreadKey, if value then "1" else "0")

  /** フィード更新間隔の保存キー兼変更イベント名 */
  val FeedSecondsKey = "3ch:feed:seconds"

  /**
    * フィードの自動更新間隔を返します
    *
    * 未設定または1〜3600秒の範囲外なら5秒
    *
    * @return 更新間隔（秒）
    */
  def feedSeconds: Int = read(FeedSecondsKey).flatMap(_.toIntOption).filter(n => n >= 1 && n <= 3600).getOrElse(5)

  /**
    * フィードの更新間隔を保存して変更を通知します
    *
    * 保存できない場合も同じウィンドウに通知する
    *
    * @param value 更新間隔（秒）
    */
  def setFeedSeconds(value: Int): Unit = {
    write(FeedSecondsKey, value.toString)
    dom.window.dispatchEvent(new dom.Event(FeedSecondsKey))
    ()
  }

  /**
    * 指定したキーの値を読み取ります
    *
    * 未設定または読み取り失敗時はNone
    *
    * @param key 保存キー
    * @return 保存値
    */
  def read(key: String): Option[String] = Try(Option(dom.window.localStorage.getItem(key))).toOption.flatten

  /**
    * 指定したキーに値を保存します
    *
    * @param key 保存キー
    * @param value 保存値
    */
  def write(key: String, value: String): Unit = {
    Try(dom.window.localStorage.setItem(key, value))
    ()
  }

  /**
    * 指定したキーの値を削除します
    *
    * @param key 保存キー
    */
  def remove(key: String): Unit = {
    Try(dom.window.localStorage.removeItem(key))
    ()
  }
}
