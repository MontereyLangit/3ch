package io._3ch.bbsclient.islands

import io._3ch.bbsclient.islands.components.posting.PostingForm
import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.common.model.BoardId
import io._3ch.common.islands.BoardDetailsProps
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

import japgolly.scalajs.react.vdom.HtmlTagOf
import org.scalajs.dom
import scala.scalajs.js
import scala.scalajs.js.URIUtils

/**
  * 板概要・板設定・新規スレッド作成のボタンとパネル
  */
object BoardDetailsIsland {

  /**
    * 板情報のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.common.islands.BoardDetailsProps]("board-details")
  @JSExportTopLevel("BoardDetailsJs", "island-board-details")
  def boardDetails(): IslandExport[BoardDetailsProps] = IslandExport("BoardDetailsJs", BoardDetailsProps.fields)(render)

  /**
    * 板情報パネルのprops
    *
    * @param bbs 板ID
    * @param headText 板概要とローカルルール
    * @param settingsText 板設定
    * @param posting 新規スレッド作成フォームのprops
    */
  final case class Props(bbs: BoardId, headText: String, settingsText: String, posting: PostingForm.Props)

  /**
    * 板情報パネルのpropsの変換
    */
  object Props {

    /**
      * JavaScriptの値を板情報パネルのpropsに変換します
      *
      * 板IDまたは投稿フォームが不正な場合はNone
      *
      * @param raw 検証済みのprops
      * @return 板情報パネルのprops
      */
    def fromJs(raw: BoardDetailsProps): Option[Props] = {
      for {
        bbs <- BoardId.create(raw.bbs).toOption
        posting <- PostingForm.Props.fromJs(raw.postingForm)
      } yield Props(bbs, raw.headText, raw.settingsText, posting)
    }
  }

  /** 各パネルのIDとボタンの表示名 */
  private val buttons = List(
    "board-rules" -> "板概要・ローカルルール",
    "board-settings" -> "板設定",
    "board-new-thread" -> "新規スレッド作成"
  )

  private def button(id: String, label: String, isExpanded: Boolean, toggle: Callback) = {
    <.button(
      ^.key := id,
      ^.`type` := "button",
      ^.className := "cursor-pointer border-0 bg-transparent px-1 py-[3px] text-xs hover:text-[#2464b5]",
      VdomAttr("data-board-panel") := id,
      VdomAttr("aria-expanded") := isExpanded.toString,
      VdomAttr("aria-controls") := id,
      ^.onClick --> toggle,
      <.span(^.aria.hidden := true, if isExpanded then "▾ " else "▸ "),
      label
    )
  }

  /** 板情報の開閉ボタンと選択中のパネル */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      current <- useState(Option.empty[String])
      _ <- useEffectOnMount(CallbackTo {
        val cancel: js.Function1[dom.Event, Unit] = _ => current.setState(None).runNow()
        val dialogs = buttons.flatMap { case (id, _) => Option(dom.document.getElementById(id)) }
        dialogs.foreach(_.addEventListener("cancel", cancel))
        Callback(dialogs.foreach(_.removeEventListener("cancel", cancel)))
      })
    } yield {
      def toggle(id: String): Callback = {
        val opening = !current.value.contains(id)
        current.setState(Option.when(opening)(id)) >> Callback {
          val panel = dom.document.getElementById(id)
          val dialog = panel.asInstanceOf[js.Dynamic]
          if js.isUndefined(dialog.showModal) then {
            if opening then panel.setAttribute("open", "") else panel.removeAttribute("open")
          } else if opening then {
            panel.removeAttribute("hidden")
            dialog.showModal()
          } else dialog.close()
          ()
        }
      }
      def content(id: String): VdomNode = id match {
        case "board-rules" =>
          <.div(^.dangerouslySetInnerHtml := props.headText)
        case "board-settings" =>
          <.div(
            <.pre(^.className := "m-0 whitespace-pre-wrap font-mono text-xs", props.settingsText),
            <.a(^.href := s"/${URIUtils.encodeURIComponent(props.bbs.value)}/SETTING.TXT", "SETTING.TXT")
          )
        case _ =>
          PostingForm.Component(props.posting)
      }
      <.div(
        ^.className := "contents",
        <.div(
          ^.className := "board-details mt-[9px] flex flex-wrap items-center gap-2",
          buttons.toVdomArray { case (id, label) => button(id, label, current.value.contains(id), toggle(id)) },
          <.a(
            ^.className := "px-1 py-[3px] text-xs",
            ^.href := s"/${props.bbs.value}/?type=feed",
            <.span(^.aria.hidden := true, "▸ "),
            "スレッドフィード"
          )
        ),
        buttons.toVdomArray { case (id, label) =>
          HtmlTagOf[dom.html.Element]("dialog")(
            ^.key := id,
            ^.id := id,
            ^.className := "board-panel board-modal",
            ^.hidden := !current.value.contains(id),
            ^.aria.label := label,
            <.div(
              ^.className := "modal-head",
              <.h2(s"■ $label"),
              <.button(^.`type` := "button", ^.aria.label := "閉じる", ^.onClick --> toggle(id), "×")
            ),
            content(id)
          )
        }
      )
    }
  }

  /**
    * 板情報パネルを描画します
    *
    * propsを変換できない場合は何も表示しない
    *
    * @param raw 検証済みのprops
    * @return 板情報パネル
    */
  def render(raw: BoardDetailsProps): VdomNode = Props.fromJs(raw).fold[VdomNode](EmptyVdom)(Component(_))
}
