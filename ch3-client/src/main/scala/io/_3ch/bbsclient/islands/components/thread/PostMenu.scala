package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.islands.components.layouts.DialogHook
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.HtmlTagOf
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * レス操作メニューのウィンドウ
  *
  * 開いている間だけ描画すること
  * 押した要素の近くに開き、外側のクリックとEscキーで閉じる
  */
private[thread] object PostMenu {

  /**
    * レス操作メニューのProps
    *
    * @param number レス番号
    * @param anchor 押した要素の画面上の位置
    * @param path レスのURL
    * @param link レスのURLを開くリンク（パス、文言、クラス）
    * @param copies コピーする項目（文言と内容）
    * @param reply 返信を始める処理
    * @param mute このレスのIDを隠す処理（IDがなければNone）
    * @param openSettings 閲覧設定を開く処理
    * @param onClose ウィンドウを閉じる処理
    */
  final case class Props(
      number: Int,
      anchor: dom.DOMRect,
      path: String,
      link: (String, String, String) => VdomElement,
      copies: List[(String, String)],
      reply: Callback,
      mute: Option[Callback],
      openSettings: Callback,
      onClose: Callback
  )

  /** 画面の端との間隔（px） */
  private val Margin = 8.0

  /** ウィンドウのクラス（共通モーダルと違い、角を丸くする） */
  private val windowClass =
    """menu fixed m-0 max-h-[calc(100dvh-16px)] w-[240px] max-w-[calc(100vw-16px)] overflow-y-auto overscroll-contain rounded-xl border
      | border-[#0000001a] bg-white p-0 text-left text-[14px] leading-[1.4] text-[#333] shadow-[0_8px_32px_#00000040] backdrop:bg-transparent
      | motion-safe:transition motion-safe:duration-150 motion-safe:starting:scale-95 motion-safe:starting:opacity-0""".stripMargin
      .replace("\n", "")

  /** 項目のクラス */
  private val itemClass =
    "no-underline block w-full px-4 py-2 text-left text-[#333] hover:bg-[#eef3f8] focus-visible:bg-[#eef3f8] focus-visible:outline-none"

  /** 項目のまとまりのクラス */
  private val groupClass = "border-t border-[#0000001a] py-1.5 first:border-t-0"

  private def item(label: String, action: Callback): VdomElement =
    <.button(^.key := label, ^.`type` := "button", ^.className := itemClass, ^.onClick --> action, label)

  private def heading(label: String): VdomElement = <.div(^.className := "px-4 pt-1 pb-0.5 text-[12px] text-[#6b7480]", label)

  /**
    * 押した要素の下に置き、収まらなければ上か画面内に寄せます
    *
    * @param anchor 押した要素の位置
    * @param element ウィンドウの要素
    */
  private def place(anchor: dom.DOMRect, element: dom.html.Element): Unit = {
    val (width, height) = (element.offsetWidth, element.offsetHeight)
    val above = anchor.top - height - 4
    val below = anchor.bottom + 4
    val bottom = dom.window.innerHeight - height - Margin
    val top = if below <= bottom then below else if above >= Margin then above else math.max(Margin, bottom)
    element.style.left = s"${math.max(Margin, math.min(anchor.left, dom.window.innerWidth - width - Margin))}px"
    element.style.top = s"${top}px"
  }

  /** レス操作メニュー */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      dialog <- DialogHook.useDialog(props.onClose)
      notice <- useState("")
      _ <- useEffectOnMount(CallbackTo {
        dialog.ref.foreach(place(props.anchor, _)).runNow()
        // 画面の大きさが変わると押した要素の位置も変わるので閉じる
        val onResize: js.Function1[dom.Event, Unit] = _ => props.onClose.runNow()
        dom.window.addEventListener("resize", onResize)
        Callback(dom.window.removeEventListener("resize", onResize))
      })
    } yield {
      val close = dialog.hide >> props.onClose
      def copy(text: String): Callback = Callback {
        Future.delegate(dom.window.navigator.clipboard.writeText(text).toFuture)
          .onComplete(result => notice.setState(if result.isSuccess then "コピーしました。" else "コピーできませんでした。").runNow())
      }
      HtmlTagOf[dom.html.Element]("dialog")(
        ^.className := windowClass,
        ^.aria.label := s"${props.number}番のレスの操作",
        ^.onClick ==> ((event: ReactMouseEvent) => if event.target == event.currentTarget then close else Callback.empty),
        <.div(
          <.div(
            ^.className := groupClass,
            item(s">>${props.number} へ返信", close >> props.reply),
            <.div(
              ^.onClick --> close,
              props.link(props.path, "このレスを開く", itemClass),
              <.a(^.className := itemClass, ^.href := props.path, ^.target := "_blank", ^.rel := "noopener", "別タブで開く")
            )
          ),
          <.div(
            ^.className := groupClass,
            heading("コピー"),
            props.copies.toVdomArray((label, text) => item(label, copy(text))),
            <.div(^.role := "status", ^.className := "px-4 text-[12px] text-[#1a7f37]", notice.value)
          ),
          <.div(
            ^.className := groupClass,
            heading("表示"),
            props.mute.whenDefined(mute => item("このIDをミュート", close >> mute)),
            item("NGワード・閲覧設定", close >> props.openSettings)
          )
        )
      ).withRef(dialog.ref)
    }
  }
}
