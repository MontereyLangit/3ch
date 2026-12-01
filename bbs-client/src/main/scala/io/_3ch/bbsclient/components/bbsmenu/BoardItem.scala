package io._3ch.bbsclient.components.bbsmenu

import io._3ch.bbsclient.bbsmenu.Board
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/** 板一覧の 1 行。external はサイトの外へのリンクかどうか。外へのリンクは別タブで開く */
object BoardItem {
  final case class Props(board: Board, external: Boolean)

  final val Component = ScalaFnComponent[Props] { props =>
    val link =
      if props.external then
        <.a(
          ^.className := "text-[#06f] hover:underline",
          ^.href := props.board.href,
          ^.target := "_blank",
          ^.rel := "noopener",
          props.board.name
        )
      else <.a(^.className := "text-[#06f] hover:underline", ^.href := props.board.href, props.board.name)
    <.li(^.className := "py-[3px] pr-4", link)
  }
}
