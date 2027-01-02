package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.storage.BrowserStorage
import io._3ch.bbsclient.model.thread.PostFilter
import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * レスの非表示条件の保存と同期
  */
private[islands] object PostFilterHook {

  /** ミュート対象のIDの保存キー */
  private val MutedKey = "3ch:mute"

  /** NGワードの保存キー */
  private val WordsKey = "3ch:ngWords"

  /** 保存した条件が変わったことを、同じ画面の他のスレに知らせるイベント */
  private val Changed = "3ch:filter"

  private def load(): PostFilter = {
    def read(key: String): Vector[String] = BrowserStorage.read(key).fold(Vector.empty)(PostFilter.lines)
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
