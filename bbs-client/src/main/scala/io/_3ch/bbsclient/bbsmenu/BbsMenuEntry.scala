package io._3ch.bbsclient.bbsmenu

import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.scalajs.js.annotation.JSExportTopLevel

/** /bbsmenu.html に読み込む専用のエントリ。サーバーの一覧を読み取って検索・開閉つきの一覧に置き換える */
object BbsMenuEntry {
  private val RootId = "bbsmenu-root"

  private val ElementNode = 1
  private val TextNode = 3

  private def toNode(node: dom.Node): Option[MenuNode] = node.nodeType match {
    case TextNode => Some(MenuNode.Text(node.textContent))
    case ElementNode =>
      val element = node.asInstanceOf[dom.Element]
      element.tagName.toLowerCase match {
        case "a" => Option(element.getAttribute("href")).map(MenuNode.Link(_, element.textContent.trim))
        case "b" => Some(MenuNode.Heading(element.textContent.trim))
        case _ => None
      }
    case _ => None
  }

  /** 専ブラ向けの一覧（最初の font 要素）を読み取って置き換える。読み取れる板が無ければ何もしない */
  def mount(document: dom.Document): Unit = {
    val legacy = Option(document.querySelector("body > font"))
    for {
      list <- legacy if document.getElementById(RootId) == null
      menu = BbsMenuModel.parse(List.range(0, list.childNodes.length).flatMap(i => toNode(list.childNodes(i))))
      if menu.boardCount > 0
    } {
      val root = document.createElement("div")
      root.id = RootId
      list.parentNode.insertBefore(root, list)
      list.setAttribute("hidden", "")
      ReactDOMClient.createRoot(root).render(BbsMenuIsland.Component(BbsMenuIsland.Props(menu)).rawElement)
    }
  }

  @JSExportTopLevel("startBbsMenu", "bbsmenu")
  def start(): Unit = mount(dom.document)
}
