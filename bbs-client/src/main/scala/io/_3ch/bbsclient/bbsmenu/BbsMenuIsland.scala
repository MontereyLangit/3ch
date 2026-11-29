package io._3ch.bbsclient.bbsmenu

import io._3ch.bbsclient.islands.BrowserStorage
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/** BBSMENU の検索ボックスとカテゴリの開閉。板の並びはサーバーが返した DOM から読み取ったものをそのまま使う */
object BbsMenuIsland {

  final case class Props(menu: Menu)

  val StorageKey = "3ch:bbsmenu:collapsed"

  private def categoryId(index: Int): String = s"bbsmenu-category-$index"

  private def boardList(id: String, hidden: Boolean, boards: Vector[Board], external: Boolean): VdomElement =
    <.ul(^.id := id, ^.className := "bbsmenu-boards", ^.hidden := hidden,
      boards.toVdomArray { board =>
        <.li(^.key := board.href,
          if external then <.a(^.href := board.href, ^.target := "_blank", ^.rel := "noopener", board.name)
          else <.a(^.href := board.href, board.name))
      })

  final val Component = ScalaFnComponent[Props] { props =>
    for {
      query <- useState("")
      collapsed <- useState(BrowserStorage.read(StorageKey).map(BbsMenuModel.decode).getOrElse(Set.empty[String]))
    } yield {
      val shown = BbsMenuModel.filter(props.menu, query.value)
      val searching = BbsMenuModel.normalize(query.value).trim.nonEmpty
      val titles = props.menu.categories.flatMap(_.title).toSet
      def save(next: Set[String]): Callback = collapsed.setState(next) >> Callback(BrowserStorage.write(StorageKey, BbsMenuModel.encode(next)))
      val allCollapsed = titles.nonEmpty && titles.subsetOf(collapsed.value)

      <.div(^.className := "bbsmenu-app",
        <.div(^.className := "bbsmenu-tools",
          <.input(^.`type` := "search", ^.className := "bbsmenu-search", ^.placeholder := "板を検索", ^.aria.label := "板を検索",
            ^.autoComplete := "off", ^.value := query.value, ^.onChange ==> { (e: ReactEventFromInput) => query.setState(e.target.value) }),
          <.button(^.`type` := "button", ^.className := "bbsmenu-all", ^.disabled := titles.isEmpty,
            ^.onClick --> save(if allCollapsed then Set.empty[String] else titles),
            if allCollapsed then "すべて開く" else "すべて閉じる")),
        <.p(^.className := "bbsmenu-status", ^.role := "status", VdomAttr("aria-live") := "polite",
          if searching then (if shown.boardCount == 0 then "該当する板がありません" else s"${shown.boardCount} 件") else ""),
        shown.categories.zipWithIndex.toVdomArray { case (category, index) =>
          val id = categoryId(index)
          category.title match {
            case None => <.section(^.key := "lead", ^.className := "bbsmenu-lead", boardList(id, hidden = false, category.boards, external = true))
            case Some(title) =>
              val open = BbsMenuModel.isOpen(collapsed.value, category.title, query.value)
              <.section(^.key := title, ^.className := "bbsmenu-category",
                <.h2(<.button(^.`type` := "button", ^.className := "bbsmenu-heading",
                  VdomAttr("aria-expanded") := open.toString, VdomAttr("aria-controls") := id,
                  ^.onClick --> save(BbsMenuModel.toggle(collapsed.value, title)),
                  <.span(^.className := "bbsmenu-caret", ^.aria.hidden := true, if open then "▾" else "▸"),
                  title, <.span(^.className := "bbsmenu-count", s"${category.boards.size}"))),
                boardList(id, !open, category.boards, external = false))
          }
        },
        if props.menu.notice.isEmpty then TagMod.empty else <.p(^.className := "bbsmenu-notice", props.menu.notice))
    }
  }
}
