package io._3ch.bbsclient.islands

import org.scalajs.dom

import scala.util.Try

/**
 * localStorage を読み書きする。
 * ブラウザ設定で無効にされていても例外にしない
 */
private[bbsclient] object BrowserStorage {
  private val DirectKey = "3ch:feed:direct"
  def openThreadsDirectly: Boolean = read(DirectKey).contains("1")
  def setOpenThreadsDirectly(value: Boolean): Unit = write(DirectKey, if value then "1" else "0")

  val FeedSecondsKey = "3ch:feed:seconds"
  def feedSeconds: Int = read(FeedSecondsKey).flatMap(_.toIntOption).filter(n => n >= 1 && n <= 3600).getOrElse(5)

  def setFeedSeconds(value: Int): Unit = {
    write(FeedSecondsKey, value.toString)
    dom.window.dispatchEvent(new dom.Event(FeedSecondsKey))
    ()
  }

  def read(key: String): Option[String] = Try(Option(dom.window.localStorage.getItem(key))).toOption.flatten

  def write(key: String, value: String): Unit = {
    Try(dom.window.localStorage.setItem(key, value))
    ()
  }

  def remove(key: String): Unit = {
    Try(dom.window.localStorage.removeItem(key))
    ()
  }
}
