package io._3ch.bbsclient.components.bbsmenu

import io._3ch.bbsclient.bbsmenu.Board
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/** 見出しのあるカテゴリ。見出しのボタンで板の一覧を開閉する */
object BoardCategory {
  final case class Props(id: String, title: String, boards: Vector[Board], open: Boolean, toggle: Callback)

  final val Component = ScalaFnComponent[Props] { props =>
    <.section(
      ^.className := "mb-2",
      <.h2(
        ^.className := "m-0 text-sm",
        <.button(
          ^.`type` := "button",
          ^.className :=
            "flex w-full cursor-pointer items-center border-0 border-b border-solid border-[#dcdcdc] bg-transparent px-1 py-1.5 text-left font-bold text-[#cc3300]",
          VdomAttr("aria-expanded") := props.open.toString,
          VdomAttr("aria-controls") := props.id,
          ^.onClick --> props.toggle,
          <.span(^.className := "inline-block w-[1.2em]", ^.aria.hidden := true, if props.open then "▾" else "▸"),
          props.title,
          <.span(^.className := "ml-1.5 text-xs font-normal text-[#697785]", props.boards.size.toString)
        )
      ),
      <.ul(
        ^.id := props.id,
        ^.hidden := !props.open,
        ^.className := "m-0 grid list-none grid-cols-3 p-0 pl-[1.2em] pt-1 max-[900px]:grid-cols-2 max-[480px]:grid-cols-1",
        props.boards.toVdomArray(board => BoardItem.Component.withKey(board.href)(BoardItem.Props(board, external = false)))
      )
    )
  }
}
