package io._3ch.ch3.common.components

import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * スレッドの検索フォーム
  *
  * 検索語と並び順を、表示中のURLのクエリにして開き直す
  */
object SearchFormComponent {

  /**
    * 画面ごとの見た目
    *
    * @param form フォームに加えるクラス
    * @param field 検索欄と並び順に加えるクラス
    * @param select 並び順に加えるクラス
    */
  enum Design(val form: String, val field: String, val select: String) {
    case Subback extends Design(
          "flex-1 gap-1.5",
          "border-[#ccc] px-2.5 [font-weight:lighter] [font-family:Hiragino_Sans,sans-serif]",
          """appearance-none bg-white bg-[url(/static/select.svg)] bg-[position:right_10px_center] bg-no-repeat
          | pr-7""".stripMargin.replace("\n", "")
        )
    case Feed extends Design("gap-[5px]", "border-[#97b0a3] px-2", "shrink-0 bg-white")
  }

  /**
    * 検索フォームのprops
    *
    * @param query 検索語
    * @param sort 並び順（new、speed、res）
    * @param placeholder 検索欄の案内
    * @param newLabel 並び順のnewの表示名
    * @param design 画面ごとの見た目
    * @param tab 引き継ぐフィードのタブ（フィード以外ではNone）
    */
  final case class Props(query: String, sort: String, placeholder: String, newLabel: String, design: Design, tab: Option[String] = None)

  /** 検索フォーム */
  final val Component = ScalaFnComponent[Props] { props =>
    val field = s"h-8 min-w-0 border text-[#555] focus:border-[#9b4dca] focus:outline-none ${props.design.field}"
    <.form(
      ^.className := s"ml-auto flex max-w-full flex-wrap items-center justify-end max-md:basis-full ${props.design.form}",
      ^.method := "get",
      props.tab.whenDefined(tab => <.input(^.`type` := "hidden", ^.name := "tab", ^.value := tab)),
      <.input(
        ^.id := "board-search",
        ^.className := s"max-w-[504px] flex-1 rounded-l-[4px] bg-white text-[15px] max-md:text-[16px] $field",
        ^.`type` := "search",
        ^.name := "q",
        ^.defaultValue := props.query,
        ^.placeholder := props.placeholder,
        ^.aria.label := "スレッドを検索"
      ),
      <.button(
        ^.`type` := "submit",
        ^.className := "-ml-1.5 inline-flex h-8 items-center rounded-r-[4px] bg-[#4d9bde] px-3 py-[5px] text-white",
        <.img(^.src := "/static/magni.png", ^.alt := "", ^.className := "mr-[3px] size-3"),
        "検索"
      ),
      <.select(
        ^.name := "sort",
        ^.className := s"rounded-[4px] $field ${props.design.select}",
        ^.defaultValue := props.sort,
        ^.aria.label := "並び順",
        <.option(^.value := "new", props.newLabel),
        <.option(^.value := "speed", "勢い順"),
        <.option(^.value := "res", "レス数順")
      )
    )
  }
}
