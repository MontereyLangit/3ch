package io._3ch.bbsclient.islands

import io._3ch.bbsclient.islands.components.layouts.RModal
import io._3ch.bbsclient.islands.components.posting.PostingForm
import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.ch3.common.model.BoardId
import io._3ch.ch3.common.islands.BoardDetailsProps
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 板概要・板設定・新規スレッド作成のボタンとモーダル
  */
object BoardDetailsIsland {

  /**
    * 板情報のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.BoardDetailsProps]("board-details")
  @JSExportTopLevel("BoardDetailsJs", "island-board-details")
  def boardDetails(): IslandExport[BoardDetailsProps] = IslandExport("BoardDetailsJs", BoardDetailsProps.fields)(render)

  /**
    * 板情報のprops
    *
    * @param bbs 板ID
    * @param headText 板概要とローカルルール
    * @param settingsText 板設定
    * @param posting 新規スレッド作成フォームのprops
    */
  final case class Props(bbs: BoardId, headText: String, settingsText: String, posting: PostingForm.Props)

  /**
    * 板情報のpropsの変換
    */
  object Props {

    /**
      * JavaScriptの値を板情報のpropsに変換します
      *
      * 板IDまたは投稿フォームが不正な場合はNone
      *
      * @param raw 検証済みのprops
      * @return 板情報のprops
      */
    def fromJs(raw: BoardDetailsProps): Option[Props] = {
      for {
        bbs <- BoardId.create(raw.bbs).toOption
        posting <- PostingForm.Props.fromJs(raw.postingForm)
      } yield Props(bbs, raw.headText, raw.settingsText, posting)
    }
  }

  /**
    * 板情報のモーダル
    *
    * @param label ボタンと見出しの文言
    */
  private enum Panel(val label: String) {
    case Rules extends Panel("板概要・ローカルルール")
    case Settings extends Panel("板設定")
    case NewThread extends Panel("新規スレッド作成")
  }

  private def content(panel: Panel, props: Props): VdomNode = panel match {
    case Panel.Rules    => <.div(^.dangerouslySetInnerHtml := props.headText)
    case Panel.Settings => <.div(
        <.pre(^.className := "m-0 whitespace-pre-wrap font-mono text-xs", props.settingsText),
        <.a(^.href := s"/${props.bbs.value}/SETTING.TXT", "SETTING.TXT")
      )
    case Panel.NewThread => PostingForm.Component(props.posting)
  }

  /** 板情報のボタンと選択中のモーダル */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      current <- useState(Option.empty[Panel])
    } yield React.Fragment(
      <.div(
        ^.className := "board-details mt-[9px] flex flex-wrap items-center gap-2",
        Panel.values.toVdomArray { panel =>
          <.button(
            ^.key := panel.label,
            ^.`type` := "button",
            ^.className := "cursor-pointer border-0 bg-transparent px-1 py-[3px] text-[12px] hover:text-[#2464b5] noscript:hidden",
            VdomAttr("aria-haspopup") := "dialog",
            ^.onClick --> current.setState(Some(panel)),
            <.span(^.aria.hidden := true, "▸ "),
            panel.label
          )
        },
        <.a(
          ^.className := "px-1 py-[3px] text-[12px] text-inherit hover:text-[#2464b5]",
          ^.href := s"/${props.bbs.value}/",
          <.span(^.aria.hidden := true, "▸ "),
          "スレッドフィード"
        )
      ),
      current.value.fold[VdomNode](EmptyVdom) { panel =>
        RModal.Component(RModal.Props(panel.label, current.setState(None), content(panel, props)))
      }
    )
  }

  /**
    * 板情報を描画します
    *
    * propsを変換できない場合は何も表示しない
    *
    * @param raw 検証済みのprops
    * @return 板情報
    */
  def render(raw: BoardDetailsProps): VdomNode = Props.fromJs(raw).fold[VdomNode](EmptyVdom)(Component(_))
}
