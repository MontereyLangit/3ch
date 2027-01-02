package io._3ch.bbsclient.islands.components.feed

import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.islands.components.thread.ThreadView
import io._3ch.bbsclient.model.thread.ThreadRows
import io._3ch.ch3.common.model.ThreadSelection
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * フィードの上に重ねて、スレッド本体だけを出すウィンドウ
  */
private[feed] object ThreadWindow {

  /**
    * スレッドのウィンドウのProps
    *
    * @param title スレッドタイトル
    * @param url 全レス表示のURL
    * @param path 表示するURL（レスの範囲を含む）
    * @param rows 取得したレス（取得が終わっていなければNone）
    * @param form 返信フォームのProps
    * @param open ウィンドウに表示するURLを変える処理
    * @param onClose ウィンドウを閉じる処理
    */
  final case class Props(
      title: String,
      url: String,
      path: String,
      rows: Option[ThreadRows],
      form: PostingForm.Props,
      open: String => Callback,
      onClose: Callback
  )

  /** ウィンドウのクラス */
  private val windowClass =
    """window absolute left-[3em] z-10 mt-[1em] max-h-[85dvh] w-[calc(100%-4em)] overflow-y-auto overscroll-contain border border-[lavender]
      | bg-[lavender] text-black no-underline opacity-95 [border-style:outset]""".stripMargin.replace("\n", "")

  private def content(props: Props, rows: ThreadRows): VdomNode = {
    val selection = props.path.stripPrefix(props.url).takeWhile(c => c != '/' && c != '?' && c != '#')
    val view = for {
      range <- ThreadSelection.parse(selection)
      (start, end) = range.bounds(rows.rows.lastOption.fold(0)(_.number))
      shown = rows.filter(row => row.number > start && row.number <= end)
      if shown.rows.nonEmpty
    } yield ThreadView.Component.withKey(props.path)(ThreadView.Props(
      props.title,
      props.url,
      shown,
      range.follows,
      List(props.url -> "全部", s"${props.url}1-100" -> "1-100", s"${props.url}l50" -> "最新50"),
      props.form
    ))
    view.fold[VdomNode](<.p("表示するレスがありません。"))(identity)
  }

  /** スレッドのウィンドウ */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      titleId <- useId
      closing <- useRef(props.onClose)
      _ <- useEffect(Callback { closing.value = props.onClose })
      close <- useRefToVdom[dom.html.Button]
      _ <- useEffectOnMount(CallbackTo {
        val previous = Option(dom.document.activeElement).collect { case element: dom.html.Element => element }
        val escape: js.Function1[dom.KeyboardEvent, Unit] = event =>
          if event.key == "Escape" && dom.document.querySelector("dialog[open]") == null then closing.value.runNow()
        close.foreach(_.focus()).runNow()
        dom.document.addEventListener("keydown", escape)
        Callback {
          dom.document.removeEventListener("keydown", escape)
          previous.filter(_.isConnected).foreach(_.focus())
        }
      })
    } yield {
      // 同じスレの別の範囲へのリンクは、ウィンドウの中で開く
      def follow(event: ReactMouseEventFromHtml): Callback = {
        val modified = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
        Option(event.target.closest("a[href]")).map(_.getAttribute("href"))
          .filter(path => path.startsWith(props.url) && !modified && !event.defaultPrevented)
          .fold(Callback.empty)(path => event.preventDefaultCB >> props.open(path))
      }
      <.section(
        ^.className := windowClass,
        ^.role := "dialog",
        ^.aria.labelledBy := titleId,
        ^.onClick ==> follow,
        <.div(
          ^.className := "window-content m-[0.5em_0.5em_0]",
          <.div(
            ^.className := "sticky top-0 z-[1] flex items-start justify-between bg-[lavender]",
            <.b(^.id := titleId, ^.className := "min-w-0 text-[16px] [overflow-wrap:anywhere]", props.title),
            <.button(
              ^.`type` := "button",
              ^.className := "shrink-0 px-2 text-[28px] leading-none",
              ^.aria.label := "閉じる",
              ^.onClick --> props.onClose,
              "×"
            ).withRef(close)
          ),
          props.rows.fold[VdomNode](<.p("読み込み中…"))(content(props, _))
        )
      )
    }
  }
}
