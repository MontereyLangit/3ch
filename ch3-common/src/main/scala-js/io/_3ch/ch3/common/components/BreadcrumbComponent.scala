package io._3ch.ch3.common.components

import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 板までのパンくずリスト
  */
object BreadcrumbComponent {

  /** パンくずリストのクラス */
  val Class: String = "topmenu [&_a]:[font-family:Hiragino_Sans,sans-serif]"

  /**
    * パンくずリストのprops
    *
    * @param href 板のURL
    * @param title 板の表示名
    * @param css 画面ごとに加えるクラス
    */
  final case class Props(href: String, title: String, css: String)

  /** パンくずリスト */
  final val Component = ScalaFnComponent[Props] { props =>
    <.nav(
      ^.className := s"$Class ${props.css}",
      <.a(^.href := "/", "３ちゃんねる"),
      "＞",
      <.a(^.href := "/bbsmenu.html", "BBS"),
      "＞",
      <.a(^.href := props.href, props.title)
    )
  }
}
