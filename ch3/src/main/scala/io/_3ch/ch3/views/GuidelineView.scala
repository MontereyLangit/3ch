package io._3ch.ch3.views

import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.views.components.layout.{FooterComponent, HeaderComponent, Layout}
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * ３ちゃんねるガイド画面
  */
object GuidelineView {

  /** 画面の見出しとページタイトル */
  val Title: String = "使い方＆注意"

  /** 左メニューに出す板を受け取って、ガイドを描画するコンポーネント */
  final val Component = ScalaFnComponent[Vector[BoardMenuEntry]] { menu =>
    <.div(
      ^.className := s"${Layout.PageClass} ${Layout.TextClass}",
      HeaderComponent.Component(menu),
      <.main(
        ^.className := Layout.MainClass,
        <.h1(^.className := Layout.TitleClass, Title),
        <.hr(^.className := Layout.SeparatorClass),
        <.p("準備中"),
        FooterComponent.Component()
      )
    )
  }
}
