package io._3ch.common.components

import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 板までのパンくずリスト
  */
object BreadcrumbComponent {

  /**
    * パンくずリストのprops
    *
    * @param href 板のURL
    * @param title 板の表示名
    */
  final case class Props(href: String, title: String)

  /** パンくずリスト */
  final val Component = ScalaFnComponent[Props] { props =>
    <.nav(
      ^.className := "topmenu",
      <.a(^.href := "/", "３ちゃんねる"),
      "＞",
      <.a(^.href := "/bbsmenu.html", "BBS"),
      "＞",
      <.a(^.href := props.href, props.title)
    )
  }
}
