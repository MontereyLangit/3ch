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
    * レスを非表示にするか判定します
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

/**
  * レスの非表示条件の保存と同期
  */
private[islands] object PostFilter {

  /** ミュート対象のIDの保存キー */
  private val MutedKey = "3ch:mute"

  /** NGワードの保存キー */
  private val WordsKey = "3ch:ngWords"

  /** 保存した条件が変わったことを、同じ画面の他のスレに知らせるイベント */
  private val Changed = "3ch:filter"

  /**
    * 空行と重複を除いた行を返します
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
    * ブラウザに保存した非表示条件を読み込みます
    *
    * @return 非表示条件と保存処理のHookResult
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
