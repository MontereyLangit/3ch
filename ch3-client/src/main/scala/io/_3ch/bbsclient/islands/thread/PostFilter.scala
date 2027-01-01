package io._3ch.bbsclient.islands.thread

import io._3ch.bbsclient.islands.BrowserStorage
import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * 表示しないレスの条件
  *
  * @param muted ミュートしたID
  * @param words NGワード
  */
private[islands] final case class PostFilter(muted: Vector[String] = Vector.empty, words: Vector[String] = Vector.empty) {

  /**
    * レスを隠すかどうか
    *
    * @param row レス
    * @return IDをミュートしているか、名前・メール・ID・本文のどれかがNGワードを含むとき true
    */
  def hides(row: ThreadRows.Row): Boolean =
    muted.contains(row.id) ||
      (words.nonEmpty && {
        val text = row.text
        words.exists(text.contains)
      })
}

private[islands] object PostFilter {
  private val MutedKey = "3ch:mute"
  private val WordsKey = "3ch:ngWords"

  /** 保存した条件が変わったことを、同じ画面の他のスレに知らせるイベント */
  private val Changed = "3ch:filter"

  /**
    * 1行に1件の文字列を、空行と重複を除いて読みます
    *
    * @param text 1行に1件の文字列
    * @return 各行
    */
  def lines(text: String): Vector[String] = text.linesIterator.map(_.trim).filter(_.nonEmpty).toVector.distinct

  private def load(): PostFilter = {
    def read(key: String): Vector[String] = BrowserStorage.read(key).fold(Vector.empty)(lines)
    PostFilter(read(MutedKey), read(WordsKey))
  }

  private def save(filter: PostFilter): Callback = Callback {
    BrowserStorage.write(MutedKey, filter.muted.mkString("\n"))
    BrowserStorage.write(WordsKey, filter.words.mkString("\n"))
    dom.window.dispatchEvent(new dom.Event(Changed))
    ()
  }

  /**
    * ブラウザに保存した条件と、その保存を扱うHooks
    *
    * @return 条件と、条件を保存する処理
    */
  def usePostFilter: HookResult[(PostFilter, PostFilter => Callback)] =
    for {
      state <- useState(PostFilter())
      _ <- useEffectOnMount(CallbackTo {
        val reload: js.Function1[dom.Event, Unit] = _ => state.setState(load()).runNow()
        reload(new dom.Event(Changed))
        dom.window.addEventListener(Changed, reload)
        Callback(dom.window.removeEventListener(Changed, reload))
      })
    } yield (state.value, save)
}
