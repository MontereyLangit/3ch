package io._3ch.bbsclient.account

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.HtmlTagOf
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * 共通モーダル
  *
  * 旧画面のrModal（docs/ui/readcgi_v6.html）の見た目に合わせた、画面の上に重ねるダイアログ
  * 開いている間だけ描画すること
  * 描画すると開き、フォーカスを見出しに移す
  * Escキーと × で閉じ、フォーカスを開く前の要素に戻す
  */
private[bbsclient] object ModalDialog {

  /**
    * 共通モーダルのProps
    *
    * @param title 見出し
    * @param onClose 閉じる操作をしたときの処理
    * @param content 中身
    */
  final case class Props(title: String, onClose: Callback, content: VdomNode)

  /** dialog要素のクラス */
  private val dialogClass =
    """fixed inset-0 m-auto max-h-[calc(100dvh-24px)] w-[600px] max-w-[94vw] overflow-y-auto overscroll-contain border border-[#888]
      | bg-[#fefefe] p-0 text-left text-sm text-[#333] backdrop:bg-black/40""".stripMargin.replace("\n", "")

  /** 共通モーダル */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      titleId <- useId
      dialog <- useRefToVdom[dom.html.Element]
      heading <- useRefToVdom[dom.html.Element]
      onClose <- useRef(props.onClose)
      _ <- useLayoutEffect(Callback { onClose.value = props.onClose })
      _ <- useEffectOnMount(CallbackTo {
        val previous = Option(dom.document.activeElement).collect { case element: dom.html.Element => element }
        val onCancel: js.Function1[dom.Event, Unit] = event => {
          event.preventDefault()
          onClose.value.runNow()
        }
        val element = dialog.get.runNow()
        element.foreach { target =>
          target.addEventListener("cancel", onCancel)
          // showModal が無い環境では、重ねて表示するだけにする
          Try(target.asInstanceOf[js.Dynamic].showModal()).recover { case _ => target.setAttribute("open", "") }
        }
        heading.get.runNow().foreach(_.focus())
        Callback {
          element.foreach { target =>
            target.removeEventListener("cancel", onCancel)
            Try(target.asInstanceOf[js.Dynamic].close())
          }
          previous.filter(_.isConnected).foreach(_.focus())
        }
      })
    } yield {
      HtmlTagOf[dom.html.Element]("dialog")(
        ^.className := dialogClass,
        ^.aria.labelledBy := titleId,
        <.div(
          ^.className := "sticky top-0 z-10 flex items-center justify-between border-b border-[#f66] bg-[#fefefe] px-4 py-2",
          <.h2(^.id := titleId, ^.tabIndex := -1, ^.className := "text-base font-bold outline-none", props.title).withRef(heading),
          <.button(
            ^.`type` := "button",
            ^.className := "cursor-pointer px-2 text-[28px] leading-none font-bold",
            ^.aria.label := "閉じる",
            ^.onClick --> props.onClose,
            "×"
          )
        ),
        <.div(^.className := "p-4 [&_a]:text-[#06f] [&_a:hover]:underline", props.content)
      ).withRef(dialog)
    }
  }
}
