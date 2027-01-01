package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.model.auth.AuthError
import io._3ch.bbsclient.islands.components.layouts.FormStyles
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js

/**
  * アカウント画面で共通に使う部品
  */
private[bbsclient] object AccountUIComponent {

  /** ボタンのクラス */
  val ButtonClass: String =
    "cursor-pointer border border-[#d6dce3] bg-white px-3 py-1 hover:border-[#f66] disabled:cursor-not-allowed disabled:opacity-50"

  /** 主な操作のボタンのクラス */
  val PrimaryClass: String =
    "cursor-pointer border border-[#f66] bg-[#fff3f3] px-4 py-1.5 font-bold disabled:cursor-not-allowed disabled:opacity-50"

  /** 文字だけのボタンのクラス */
  val LinkClass: String = "cursor-pointer text-[#06f] hover:underline"

  /** 補足の文のクラス */
  val NoteClass: String = "text-xs text-[#697785]"

  /** 状態バッジの共通クラス */
  val BadgeClass: String = "inline-block rounded border px-1.5 text-xs"

  /** 有効な状態のバッジの色 */
  val GoodColor: String = "border-[#b5dfc3] bg-[#e7f5ec] text-[#1a7f37]"

  /** 途中の状態のバッジの色 */
  val CautionColor: String = "border-[#e6c98a] bg-[#fff8e6] text-[#8a5a00]"

  /** そのほかのバッジの色 */
  val PlainColor: String = "border-[#d6dce3] bg-[#f4f6f8] text-[#5f6b77]"

  /**
    * 見出しと枠の付いた区画を返します
    *
    * @param title 見出し
    * @param content 区画の内容
    * @return 区画
    */
  def section(title: String)(content: TagMod*): VdomElement =
    <.section(
      ^.className := "mt-4 first:mt-0",
      <.h3(^.className := "mb-1 font-bold", title),
      card(content*)
    )

  /**
    * 中身を罫線で区切って並べる枠を返します
    *
    * @param content 枠の内容
    * @return 枠
    */
  def card(content: TagMod*): VdomElement =
    <.div(^.className := "divide-y divide-[#e6ebf0] rounded-md border border-[#d6dce3] [&>*:empty]:hidden", content.toTagMod)

  /**
    * 左に項目、右に操作を置く行を返します
    *
    * @param title 項目の名前
    * @param note 項目の値・補足
    * @param action 操作のボタン
    * @return 行
    */
  def row(title: VdomNode, note: String)(action: VdomNode): VdomElement =
    <.div(
      ^.className := "flex flex-wrap items-center justify-between gap-x-3 gap-y-1 px-3 py-2",
      <.div(^.className := "min-w-0 flex-1 basis-48 wrap-anywhere", title, <.p(^.className := NoteClass, note)),
      action
    )

  /**
    * 折りたたんだヘルプを返します
    *
    * @param items 説明の項目
    * @return ヘルプ
    */
  def help(items: TagMod*): VdomElement =
    <.details(
      ^.className := "mt-3 text-xs",
      <.summary(^.className := "cursor-pointer text-[#697785]", "ヘルプ"),
      <.ul(^.className := "mt-1 ml-5 list-disc", items.toTagMod)
    )

  /**
    * エラーメッセージを返します
    *
    * @param error APIエラー
    * @return エラーメッセージ
    */
  def errorView(error: Option[AuthError]): VdomNode =
    error.fold[VdomNode](EmptyVdom)(error => <.p(^.role := "alert", ^.className := "my-2 font-bold text-[#f00]", AuthText.message(error)))

  /**
    * 操作結果の表示を返します
    *
    * 支援技術が変化を読み上げられるように、文言が無いときも要素を残す
    *
    * @param message 文言
    * @return 結果の表示
    */
  def statusView(message: String): VdomElement =
    <.p(
      ^.role := "status",
      ^.className := (if (message.isEmpty) "sr-only" else "mb-2 rounded-md border border-[#b5dfc3] bg-[#e7f5ec] px-2 py-1"),
      message
    )

  /**
    * 利用者の時間帯で整形した日時を返します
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
    * @param onChange 値の変更時の処理
    * @param isNumeric 数字キーボードの表示フラグ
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
          ^.className := s"block w-full max-w-sm text-base aria-invalid:border-[#f00] ${FormStyles.FieldClass}",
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
    * @param isDisabled 無効化フラグ
    * @param onConfirm 確認した後の処理
    * @param description 読み上げ用のボタン名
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
