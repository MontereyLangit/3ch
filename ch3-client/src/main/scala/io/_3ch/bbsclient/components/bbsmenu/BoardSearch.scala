package io._3ch.bbsclient.components.bbsmenu

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/** 板の検索ボックス、すべて開く／閉じるのボタン、件数の表示 */
object BoardSearch {
  final case class Props(
      query: String,
      setQuery: String => Callback,
      allCollapsed: Boolean,
      canToggleAll: Boolean,
      toggleAll: Callback,
      status: String
  )

  final val Component = ScalaFnComponent[Props] { props =>
    <.div(
      <.div(
        ^.className := "flex gap-2",
        <.input(
          ^.`type` := "search",
          ^.id := "board-search",
          ^.className :=
            "min-w-0 flex-1 border border-solid border-[#dcdcdc] bg-white px-2 py-1.5 text-base focus:border-[#06f] focus:outline-none",
          ^.placeholder := "板を検索",
          ^.aria.label := "板を検索",
          ^.autoComplete := "off",
          ^.value := props.query,
          ^.onChange ==> { (e: ReactEventFromInput) => props.setQuery(e.target.value) }
        ),
        <.button(
          ^.`type` := "button",
          ^.className :=
            "cursor-pointer whitespace-nowrap border border-solid border-[#dcdcdc] bg-white px-2.5 py-1.5 text-[13px] hover:text-[#2464b5] disabled:cursor-default disabled:text-[#aaa]",
          ^.disabled := !props.canToggleAll,
          ^.onClick --> props.toggleAll,
          if props.allCollapsed then "すべて開く" else "すべて閉じる"
        )
      ),
      <.p(^.className := "m-0 min-h-[1.6em] text-xs text-[#697785]", ^.role := "status", VdomAttr("aria-live") := "polite", props.status)
    )
  }
}
