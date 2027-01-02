package io._3ch.bbsclient.islands

import io._3ch.bbsclient.islands.components.layouts.LinkStyles
import io._3ch.bbsclient.storage.BrowserStorage
import io._3ch.bbsclient.islands.components.account.AccountNav
import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.ch3.common.islands.SiteHeaderProps
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * 共通ヘッダー
  */
object SiteHeaderIsland {

  /**
    * 共通ヘッダーのIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.SiteHeaderProps]("site-header")
  @JSExportTopLevel("SiteHeaderJs", "island-site-header")
  def siteHeader(): IslandExport[SiteHeaderProps] = IslandExport("SiteHeaderJs", SiteHeaderProps.fields)(render)

  private def focusSearch(e: ReactMouseEvent): Callback = e.preventDefaultCB >> Callback {
    Option(dom.document.getElementById("board-search")).collect { case input: dom.html.Input => input }.foreach { input =>
      Option(input.closest("details")).foreach(_.setAttribute("open", ""))
      input.focus(js.Dynamic.literal(preventScroll = true).asInstanceOf[dom.FocusOptions])
      input.asInstanceOf[js.Dynamic].scrollIntoView(js.Dynamic.literal(block = "start"))
    }
  }

  /** デスクトップ表示での左メニューの開閉状態の保存キー */
  private val MenuStateKey = "3ch:left-menu"

  private def isDesktopWidth: Boolean = dom.window.innerWidth >= 1280

  /** 左メニューと、閉じているときのつまみに共通のクラス */
  private val barClass = "fixed top-0 bottom-0 left-0 z-20 border-r border-[#bdbdbd] bg-white leading-[1.4] text-[#f33]"

  private def links(selector: String): Vector[(String, String)] = {
    val nodes = dom.document.querySelectorAll(selector)
    Vector.tabulate(nodes.length) { i =>
      val link = nodes(i)
      (link.getAttribute("href"), link.textContent)
    }.distinct.take(12)
  }

  /**
    * 共通サイドメニュー
    *
    * 初回描画はサーバーと同じ内容にし、開閉状態と検索欄の有無はマウント後に反映する
    */
  final val Component = ScalaFnComponent[SiteHeaderProps] { props =>
    for {
      mode <- useState("")
      searchable <- useState(false)
      popular <- useState(Vector.empty[(String, String)])
      _ <- useEffectOnMount(CallbackTo {
        def restore(): Unit = {
          val saved = if isDesktopWidth then BrowserStorage.read(MenuStateKey).filter(Set("open", "closed")) else None
          mode.setState(saved.getOrElse("")).runNow()
        }
        restore()
        var desktop = isDesktopWidth
        val resize: js.Function1[dom.Event, Unit] = _ => {
          if desktop != isDesktopWidth then {
            desktop = isDesktopWidth
            restore()
          }
        }
        val outside: js.Function1[dom.Event, Unit] = event => {
          if !isDesktopWidth && event.target.asInstanceOf[dom.Element].closest(".site-header, dialog") == null then
            mode.setState("").runNow()
        }
        val escape: js.Function1[dom.KeyboardEvent, Unit] = event => {
          if !isDesktopWidth && event.key == "Escape" && dom.document.querySelector("dialog[open]") == null then mode.setState("").runNow()
        }
        dom.window.addEventListener("resize", resize)
        dom.document.addEventListener("click", outside)
        dom.document.addEventListener("keydown", escape)
        popular.setState(links(".thread-link, .feed-title a")).runNow()
        searchable.setState(dom.document.getElementById("board-search") != null).runNow()
        Callback {
          dom.window.removeEventListener("resize", resize)
          dom.document.removeEventListener("click", outside)
          dom.document.removeEventListener("keydown", escape)
        }
      })
    } yield {
      def toggle(value: String) = mode.setState(value) >> Callback {
        if isDesktopWidth then BrowserStorage.write(MenuStateKey, value)
      }
      def group(title: String, entries: Vector[(String, String)]): VdomNode =
        if entries.isEmpty then EmptyVdom
        else
          <.details(
            ^.open := true,
            <.summary(^.className := "px-2.5 pt-2.5", title),
            entries.toVdomArray { case (url, label) => <.a(^.key := url, ^.className := LinkStyles.MenuItemClass, ^.href := url, label) }
          )

      // 狭い画面では開いたときだけ、広い画面では閉じるまで左メニューを出す
      val (tabClass, menuClass) = mode.value match {
        case "open"   => ("hidden", "flex shadow-[2px_0_8px_#0003] xl:shadow-none")
        case "closed" => ("", "hidden")
        case _        => ("xl:hidden", "hidden xl:flex")
      }
      <.header(
        ^.className := s"site-header menu-${mode.value} contents",
        <.button(
          ^.`type` := "button",
          ^.className :=
            s"left-menu-tab w-[18px] pt-2.5 text-start text-[12px] tracking-[.1em] [writing-mode:vertical-rl] $barClass $tabClass",
          ^.onClick --> toggle("open"),
          "▶ メニュー"
        ),
        <.nav(
          ^.className := s"left-menu w-[10em] flex-col text-[.81em] $barClass $menuClass",
          ^.aria.label := "サイドメニュー",
          <.div(
            ^.className := "min-h-0 flex-1 overflow-y-auto [scrollbar-width:thin]",
            <.a(
              ^.href := "/",
              ^.className := "block w-full px-2.5 pt-2.5",
              <.img(^.className := "h-auto w-[95%]", ^.src := "/static/3ch_logo.png", ^.alt := "３ちゃんねる")
            ),
            <.div(
              ^.className := "flex items-center justify-between pt-2.5 pr-1 pl-2.5",
              "■ ３ちゃんねる",
              <.button(
                ^.`type` := "button",
                ^.className := "text-[#888]",
                ^.aria.label := "メニューを閉じる",
                ^.onClick --> toggle("closed"),
                "◀"
              )
            ),
            <.a(^.className := LinkStyles.MenuItemClass, ^.href := "/", "ホーム"),
            <.a(^.className := LinkStyles.MenuItemClass, ^.href := "/bbsmenu.html", "BBSMENU"),
            <.a(^.className := LinkStyles.MenuItemClass, ^.href := "/guide/", "使 い 方 ＆ 注 意"),
            if searchable.value then
              <.a(
                ^.className := LinkStyles.MenuItemClass,
                ^.href := "#board-search",
                ^.onClick ==> ((e: ReactMouseEvent) => focusSearch(e) >> Callback.when(!isDesktopWidth)(mode.setState(""))),
                "検索"
              )
            else EmptyVdom,
            group("板一覧", props.boards.map(board => (board.url, board.title)).toVector),
            group("人気スレ", popular.value)
          ),
          AccountNav.Component()
        )
      )
    }
  }

  /**
    * 共通ヘッダーを描画します
    *
    * @param raw 検証済みのprops
    * @return 共通ヘッダー
    */
  def render(raw: SiteHeaderProps): VdomNode = Component(raw)
}
