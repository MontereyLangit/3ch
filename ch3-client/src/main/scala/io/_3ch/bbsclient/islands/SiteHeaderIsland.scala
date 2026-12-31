package io._3ch.bbsclient.islands

import io._3ch.bbsclient.account.AccountNav
import io._3ch.bbsclient.client.BbsMenuClient
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 共通ヘッダー
  */
object SiteHeaderIsland {

  private def focusSearch(e: ReactMouseEvent): Callback = {
    Option(dom.document.getElementById("board-search")) match {
      case Some(input: dom.html.Input) =>
        e.preventDefaultCB >> Callback {
          input.focus(js.Dynamic.literal(preventScroll = true).asInstanceOf[dom.FocusOptions])
          input.asInstanceOf[js.Dynamic].scrollIntoView(js.Dynamic.literal(block = "start"))
        }
      case _ => e.preventDefaultCB >> Callback { dom.window.location.href = "/bbsmenu.html#board-search" }
    }
  }

  private val storageKey = "3ch:left-menu"

  private def wide: Boolean = dom.window.innerWidth >= 1280

  private def links(selector: String): Vector[(String, String)] = {
    val nodes = dom.document.querySelectorAll(selector)
    Vector.tabulate(nodes.length) { i =>
      val link = nodes(i).asInstanceOf[dom.Element]
      (link.getAttribute("href"), link.textContent)
    }.distinct.take(12)
  }

  /** 共通サイドメニュー。サーバーと初回描画は同じ内容にし、開閉状態はマウント後に復元 */
  final val Component = ScalaFnComponent[js.Object] { _ =>
    for {
      header <- AutoHideHeader.useAutoHideHeader
      mode <- useState("")
      boards <- useState(Vector.empty[(String, String)])
      popular <- useState(Vector.empty[(String, String)])
      _ <- useEffectOnMount(CallbackTo {
        val controller = new dom.AbortController()
        def restore(): Unit = {
          val saved = if wide then BrowserStorage.read(storageKey).filter(Set("open", "closed")) else None
          mode.setState(saved.getOrElse("")).runNow()
        }
        restore()
        var desktop = wide
        val resize: js.Function1[dom.Event, Unit] = _ => {
          if desktop != wide then {
            desktop = wide
            restore()
          }
        }
        val outside: js.Function1[dom.Event, Unit] = event => {
          if !wide && event.target.asInstanceOf[dom.Element].closest(".site-header") == null then mode.setState("").runNow()
        }
        val escape: js.Function1[dom.KeyboardEvent, Unit] = event => {
          if !wide && event.key == "Escape" && dom.document.querySelector("dialog[open]") == null then mode.setState("").runNow()
        }
        dom.window.addEventListener("resize", resize)
        dom.document.addEventListener("click", outside)
        dom.document.addEventListener("keydown", escape)
        popular.setState(links(".thread-link, .feed-title a")).runNow()
        def readMenu(document: dom.Document): Unit = BbsMenuClient.read(document).foreach { menu =>
          val items = menu.categories.filter(_.title.isDefined).flatMap(_.boards)
          boards.setState(items.map(b => (b.href, b.name))).runNow()
        }
        if dom.document.querySelector("body > font") != null then readMenu(dom.document)
        else if dom.document.querySelector(".public-ui") != null && !js.isUndefined(dom.window.asInstanceOf[js.Dynamic].fetch) then {
          val init = new dom.RequestInit {}
          init.signal = controller.signal
          dom.fetch("/bbsmenu.html", init).toFuture.filter(_.ok).flatMap(_.arrayBuffer().toFuture).foreach { bytes =>
            if !controller.signal.aborted then {
              val parser = js.Dynamic.newInstance(js.Dynamic.global.DOMParser)()
              val html = ThreadListIsland.decodeShiftJis(bytes)
              readMenu(parser.parseFromString(html, "text/html").asInstanceOf[dom.Document])
            }
          }
        }
        Callback {
          controller.abort()
          dom.window.removeEventListener("resize", resize)
          dom.document.removeEventListener("click", outside)
          dom.document.removeEventListener("keydown", escape)
        }
      })
    } yield {
      def toggle(value: String) = mode.setState(value) >> Callback {
        if wide then BrowserStorage.write(storageKey, value)
      }
      def group(title: String, entries: Vector[(String, String)]): VdomNode =
        if entries.isEmpty then EmptyVdom
        else
          <.details(
            ^.open := true,
            <.summary(title),
            entries.toVdomArray { case (url, label) => <.a(^.key := url, ^.href := url, label) }
          )

      val hiddenClass = if header.hidden then " header-hidden" else ""
      <.header(
        ^.className := s"site-header menu-${mode.value}$hiddenClass",
        ^.onFocus --> header.onFocus,
        ^.onBlur ==> header.onBlur,
        <.button(^.`type` := "button", ^.className := "left-menu-tab", ^.onClick --> toggle("open"), "▶ メニュー"),
        <.nav(
          ^.className := "left-menu",
          ^.aria.label := "サイドメニュー",
          <.div(
            ^.className := "left-menu-scroll",
            <.a(
              ^.href := "/",
              ^.className := "left-menu-logo",
              <.img(^.src := "/static/3ch_logo.png", ^.alt := "３ちゃんねる")
            ),
            <.div(
              ^.className := "left-menu-head",
              "■ ３ちゃんねる",
              <.button(^.`type` := "button", ^.aria.label := "メニューを閉じる", ^.onClick --> toggle("closed"), "◀")
            ),
            <.a(^.href := "/", "ホーム"),
            <.a(^.href := "/bbsmenu.html", "板一覧"),
            <.a(
              ^.href := "#board-search",
              ^.onClick ==> ((e: ReactMouseEvent) => focusSearch(e) >> Callback.when(!wide)(mode.setState(""))),
              "検索"
            ),
            group("板一覧", boards.value),
            group("人気スレ", popular.value)
          ),
          <.div(
            ^.className := "left-menu-account",
            "■ アカウント",
            AccountNav.Component(),
            <.a(^.href := "/admin/", "管理者ログイン")
          )
        )
      ).withRef(header.ref)
    }
  }
}
