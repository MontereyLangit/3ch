package io._3ch.bbsclient.islands.components.layouts

import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * 開いたdialog要素への参照と操作
  *
  * @param ref dialog要素に付ける参照
  * @param hide 再描画を待たずにdialog要素を閉じる処理
  */
private[islands] final case class DialogHook(ref: Ref.ToVdom[dom.html.Element], hide: Callback)

/**
  * 描画している間だけ開くdialog要素のHooks
  */
private[islands] object DialogHook {

  private def closeElement(element: dom.html.Element): Unit = {
    val _ = Try(element.asInstanceOf[js.Dynamic].close())
  }

  /**
    * マウント時にdialog要素を開き、アンマウント時にフォーカスを開く前の要素へ戻します
    *
    * 閉じる前に別の要素へフォーカスを移した場合は戻さない
    *
    * @param onClose Escキーで閉じる処理
    * @return dialog要素への参照と操作のHookResult
    */
  def useDialog(onClose: Callback): HookResult[DialogHook] = for {
    dialog <- useRefToVdom[dom.html.Element]
    latest <- useRef(onClose)
    _ <- useLayoutEffect(Callback { latest.value = onClose })
    _ <- useEffectOnMount(CallbackTo {
      val previous = Option(dom.document.activeElement).collect { case element: dom.html.Element => element }
      val onCancel: js.Function1[dom.Event, Unit] = event => {
        event.preventDefault()
        latest.value.runNow()
      }
      val element = dialog.get.runNow()
      element.foreach { target =>
        target.addEventListener("cancel", onCancel)
        // showModal が無い環境では、重ねて表示するだけにする
        Try(target.asInstanceOf[js.Dynamic].showModal()).recover { case _ => target.setAttribute("open", "") }
      }
      Callback {
        element.foreach { target =>
          target.removeEventListener("cancel", onCancel)
          closeElement(target)
        }
        val current = Option(dom.document.activeElement)
        if current.forall(active => active == dom.document.body || element.exists(_.contains(active))) then
          previous.filter(_.isConnected).foreach(_.focus())
      }
    })
  } yield DialogHook(dialog, dialog.foreach(closeElement))
}
