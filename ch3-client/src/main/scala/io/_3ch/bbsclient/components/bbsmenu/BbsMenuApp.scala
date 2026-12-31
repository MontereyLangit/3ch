package io._3ch.bbsclient.components.bbsmenu

import io._3ch.bbsclient.bbsmenu.{BbsMenuModel, Menu}
import io._3ch.bbsclient.islands.{BrowserStorage, SiteHeaderIsland}
import scala.scalajs.js
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/** 専ブラ互換の一覧から読み取った Menu を、検索と開閉つきの一覧にして描く */
object BbsMenuApp {
  final case class Props(menu: Menu)

  val StorageKey = "3ch:bbsmenu:collapsed"

  final val Component = ScalaFnComponent[Props] { props =>
    for {
      query <- useState("")
      collapsed <- useState(BrowserStorage.read(StorageKey).map(BbsMenuModel.decode).getOrElse(Set.empty[String]))
    } yield {
      val shown = BbsMenuModel.filter(props.menu, query.value)
      val searching = BbsMenuModel.normalize(query.value).trim.nonEmpty
      val titles = props.menu.categories.flatMap(_.title).toSet
      val allCollapsed = titles.nonEmpty && titles.subsetOf(collapsed.value)
      def save(next: Set[String]): Callback = collapsed.setState(next) >>
        Callback(BrowserStorage.write(StorageKey, BbsMenuModel.encode(next)))
      val status = if !searching then "" else if shown.boardCount == 0 then "該当する板がありません" else s"${shown.boardCount} 件"

      <.div(
        ^.className := "board-ui public-ui menu-page",
        SiteHeaderIsland.Component(new js.Object),
        <.div(
          ^.className := "board-layout",
          <.main(
            ^.className := "board-main bbsmenu",
            <.nav(^.className := "topmenu", <.a(^.href := "/", "３ちゃんねる"), "＞", <.a(^.href := "/bbsmenu.html", "BBS")),
            <.hr(^.className := "topmenu-sep"),
            <.h1(^.className := "title", "BBS MENU for 3ch"),
            BoardSearch.Component(BoardSearch.Props(
              query.value,
              query.setState(_),
              allCollapsed,
              titles.nonEmpty,
              save(if allCollapsed then Set.empty[String] else titles),
              status
            )),
            shown.categories.zipWithIndex.toVdomArray { case (category, index) =>
              category.title match {
                case None =>
                  <.ul(
                    ^.key := "lead",
                    ^.className := "m-0 mb-2 flex list-none flex-wrap p-0 pt-1",
                    category.boards.toVdomArray(board => BoardItem.Component.withKey(board.href)(BoardItem.Props(board, external = true)))
                  )
                case Some(title) =>
                  BoardCategory.Component.withKey(title)(BoardCategory.Props(
                    s"bbsmenu-category-$index",
                    title,
                    category.boards,
                    BbsMenuModel.isOpen(collapsed.value, category.title, query.value),
                    save(BbsMenuModel.toggle(collapsed.value, title))
                  ))
              }
            },
            if props.menu.notice.isEmpty then TagMod.empty else <.p(^.className := "mt-4 text-xs text-[#697785]", props.menu.notice)
          ),
          <.aside(
            ^.className := "side-panel",
            <.div(
              ^.className := "side-inner",
              <.div(
                ^.className := "side-block",
                <.b("■ カテゴリ"),
                shown.categories.zipWithIndex.toVdomArray { case (category, i) =>
                  category.title.fold[VdomNode](EmptyVdom)(label => <.a(^.key := label, ^.href := s"#bbsmenu-category-$i", label))
                }
              )
            )
          )
        )
      )
    }
  }
}
