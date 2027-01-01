package io._3ch.common.components

import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * スレッドの検索フォーム
  *
  * 検索語と並び順を、表示中のURLのクエリにして開き直す
  */
object SearchFormComponent {

  /**
    * 検索フォームのprops
    *
    * @param query 検索語
    * @param sort 並び順（new、speed、res）
    * @param placeholder 検索欄の案内
    * @param newLabel 並び順のnewの表示名
    * @param tab 引き継ぐフィードのタブ（フィード以外ではNone）
    */
  final case class Props(query: String, sort: String, placeholder: String, newLabel: String, tab: Option[String] = None)

  /** 検索フォーム */
  final val Component = ScalaFnComponent[Props] { props =>
    <.form(
      ^.className := "search-input",
      ^.method := "get",
      props.tab.whenDefined(tab => <.input(^.`type` := "hidden", ^.name := "tab", ^.value := tab)),
      <.input(
        ^.id := "board-search",
        ^.`type` := "search",
        ^.name := "q",
        ^.defaultValue := props.query,
        ^.placeholder := props.placeholder,
        ^.aria.label := "スレッドを検索"
      ),
      <.button(^.`type` := "submit", <.img(^.src := "/static/magni.png", ^.alt := ""), "検索"),
      <.select(
        ^.name := "sort",
        ^.defaultValue := props.sort,
        ^.aria.label := "並び順",
        <.option(^.value := "new", props.newLabel),
        <.option(^.value := "speed", "勢い順"),
        <.option(^.value := "res", "レス数順")
      )
    )
  }
}
