package io._3ch.bbsclient.client

import io._3ch.bbsclient.bbsmenu.{BbsMenuModel, Menu, MenuNode}
import io._3ch.bbsclient.components.bbsmenu.BbsMenuApp
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js

/**
 * /bbsmenu.html のブラウザ側の入口。サーバーが返した専ブラ互換の一覧（body 直下の font 要素）を読み取り、
 * Tailwind のスタイルシートを読み込んでから、一覧を BbsMenuApp に置き換える
 */
object BbsMenuClient {
  val StylesheetHref = "/static/assets/client.css"

  private val ElementNode = 1
  private val TextNode = 3
  private val LegacySelector = "body > font"

  private def toNode(node: dom.Node): Option[MenuNode] = node.nodeType match {
    case TextNode    => Some(MenuNode.Text(node.textContent))
    case ElementNode =>
      val element = node.asInstanceOf[dom.Element]
      element.tagName.toLowerCase match {
        case "a" => Option(element.getAttribute("href")).map(MenuNode.Link(_, element.textContent.trim))
        case "b" => Some(MenuNode.Heading(element.textContent.trim))
        case _   => None
      }
    case _ => None
  }

  /** 読み取れる板が無ければ None */
  def read(document: dom.Document): Option[Menu] = {
    Option(document.querySelector(LegacySelector))
      .map(list => BbsMenuModel.parse(List.range(0, list.childNodes.length).flatMap(i => toNode(list.childNodes(i)))))
      .filter(_.boardCount > 0)
  }

  /** 元の一覧は DOM に残し、hidden で隠す */
  def hideLegacy(document: dom.Document): Unit = Option(document.querySelector(LegacySelector)).foreach(_.setAttribute("hidden", ""))

  /** スタイルシートを head に足し、読み込みが終わったら（失敗しても）done を呼ぶ。既に head にあれば足さずに呼ぶ */
  def loadStylesheet(document: dom.Document, done: () => Unit): Unit = {
    if document.querySelector(s"link[rel=stylesheet][href='$StylesheetHref']") != null then done()
    else {
      val link = document.createElement("link").asInstanceOf[dom.html.Link]
      link.rel = "stylesheet"
      link.href = StylesheetHref
      link.addEventListener("load", (_: dom.Event) => done())
      link.addEventListener("error", (_: dom.Event) => done())
      document.querySelector("head").appendChild(link)
      ()
    }
  }

  /** サーバー描画では何も描かず、マウント後に一覧を読み取って置き換える。読み取れる板が無ければ何もしない */
  final val Component = ScalaFnComponent[js.Object] { _ =>
    for {
      menu <- useState(Option.empty[Menu])
      _ <- useEffectOnMount(Callback {
        read(dom.document).foreach { read =>
          loadStylesheet(
            dom.document,
            () => {
              hideLegacy(dom.document)
              menu.setState(Some(read)).runNow()
            }
          )
        }
      })
    } yield menu.value.fold[VdomNode](EmptyVdom)(m => BbsMenuApp.Component(BbsMenuApp.Props(m)))
  }
}
