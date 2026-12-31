package io._3ch.bbsclient.account

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js

/**
  * アカウント画面で共通に使う部品
  */
private[bbsclient] object AccountUi {

  /** ボタンのクラス */
  val ButtonClass: String =
    "cursor-pointer border border-[#d6dce3] bg-white px-3 py-1.5 hover:border-[#f66] disabled:cursor-not-allowed disabled:opacity-50"

  /** 主な操作のボタンのクラス */
  val PrimaryClass: String =
    "cursor-pointer border border-[#f66] bg-[#fff3f3] px-4 py-1.5 font-bold disabled:cursor-not-allowed disabled:opacity-50"

  /** 文字だけのボタンのクラス */
  val LinkClass: String = "cursor-pointer text-[#06f] hover:underline"

  /** 補足の文のクラス */
  val NoteClass: String = "text-xs text-[#697785]"

  /**
    * 見出し付きの区画を作ります
    *
    * @param title 見出し
    * @param content 中身
    * @return 区画
    */
  def section(title: String)(content: TagMod*): VdomElement =
    <.section(
      ^.className := "mt-4 border-t border-[#c8c8c8] pt-3 first:mt-0 first:border-t-0 first:pt-0",
      <.h3(^.className := "mb-2 font-bold", s"■ $title"),
      content.toTagMod
    )

  /**
    * 失敗の表示を作ります
    *
    * @param error 失敗
    * @return 失敗の文言
    */
  def errorView(error: Option[AuthError]): VdomNode =
    error.fold[VdomNode](EmptyVdom)(error => <.p(^.role := "alert", ^.className := "my-2 font-bold text-[#f00]", AuthText.message(error)))

  /**
    * 操作の結果の表示を作ります
    *
    * 支援技術が変化を読み上げられるように、文言が無いときも要素を残す
    *
    * @param message 文言
    * @return 結果の表示
    */
  def statusView(message: String): VdomElement =
    <.p(
      ^.role := "status",
      ^.className := (if (message.isEmpty) "sr-only" else "my-2 border border-[#b5dfc3] bg-[#e7f5ec] px-2 py-1"),
      message
    )

  /**
    * 日時を利用者の時間帯で整形します
    *
    * @param millis Unixミリ秒
    * @return yyyy/MM/dd HH:mm 形式の日時
    */
  def dateTime(millis: Double): String = {
    val date = new js.Date(millis)
    def two(value: Double): String = if (value < 10) s"0${value.toInt}" else value.toInt.toString
    s"${date.getFullYear().toInt}/${two(date.getMonth() + 1)}/${two(date.getDate())} ${two(date.getHours())}:${two(date.getMinutes())}"
  }

  /**
    * 入力欄のProps
    *
    * @param label 見出し
    * @param hint 補足
    * @param kind inputのtype
    * @param autoComplete inputのautocomplete
    * @param value 値
    * @param problem 入力の誤り
    * @param onChange 値が変わったときの処理
    * @param isNumeric 数字のキーボードを出すか
    */
  final case class FieldProps(
      label: String,
      hint: String,
      kind: String,
      autoComplete: String,
      value: String,
      problem: Option[String],
      onChange: String => Callback,
      isNumeric: Boolean = false
  )

  /**
    * 見出しと補足の付いた入力欄
    *
    * 誤りは、一度入力欄を離れてから表示する
    */
  final val Field = ScalaFnComponent[FieldProps] { props =>
    for {
      id <- useId
      touched <- useState(false)
    } yield {
      val problem = props.problem.filter(_ => touched.value && props.value.nonEmpty)
      <.div(
        ^.className := "mb-3",
        <.label(^.htmlFor := id, ^.className := "block font-bold", props.label),
        <.input(
          ^.id := id,
          ^.className := "block w-full max-w-sm border border-[#888] bg-white px-2 py-1 text-base aria-invalid:border-[#f00]",
          ^.`type` := props.kind,
          ^.autoComplete := props.autoComplete,
          (VdomAttr("inputMode") := "numeric").when(props.isNumeric),
          ^.autoCapitalize := "none",
          ^.spellCheck := false,
          ^.required := true,
          ^.value := props.value,
          ^.aria.invalid := problem.nonEmpty,
          ^.aria.describedBy := s"$id-note",
          ^.onChange ==> ((e: ReactEventFromInput) => props.onChange(e.target.value)),
          ^.onBlur --> touched.setState(true)
        ),
        <.p(
          ^.id := s"$id-note",
          ^.className := (if (problem.isEmpty) NoteClass else "text-xs text-[#f00]"),
          problem.getOrElse(props.hint)
        )
      )
    }
  }

  /**
    * 確認の必要なボタンのProps
    *
    * @param label ボタンの文言
    * @param question 確認の文言
    * @param isDisabled 押せないか
    * @param onConfirm 確認した後の処理
    * @param description 支援技術向けの、対象が分かる名前
    */
  final case class ConfirmProps(label: String, question: String, isDisabled: Boolean, onConfirm: Callback, description: String)

  /**
    * 一度確認してから実行するボタン
    */
  final val ConfirmButton = ScalaFnComponent[ConfirmProps] { props =>
    for {
      asking <- useState(false)
    } yield {
      if (asking.value)
        <.span(
          ^.className := "inline-flex flex-wrap items-center gap-2",
          <.span(^.role := "alert", props.question),
          <.button(
            ^.key := "run",
            ^.`type` := "button",
            ^.className := s"$ButtonClass border-[#f66]",
            ^.autoFocus := true,
            ^.disabled := props.isDisabled,
            ^.onClick --> (asking.setState(false) >> props.onConfirm),
            "実行する"
          ),
          <.button(^.key := "stop", ^.`type` := "button", ^.className := ButtonClass, ^.onClick --> asking.setState(false), "やめる")
        )
      else
        <.button(
          ^.key := "ask",
          ^.`type` := "button",
          ^.className := ButtonClass,
          ^.disabled := props.isDisabled,
          ^.aria.label := props.description,
          ^.onClick --> asking.setState(true),
          props.label
        )
    }
  }
}
