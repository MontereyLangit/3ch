package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.islands.components.layouts.RModal
import io._3ch.bbsclient.model.thread.PostFilter
import io._3ch.bbsclient.model.thread.ViewSettings
import io._3ch.bbsclient.islands.components.layouts.FormStyles
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 閲覧設定・ミュート対象のID・NGワードの編集モーダル
  */
private[islands] object ViewSettingsModal {

  /**
    * 編集画面のProps
    *
    * @param settings 閲覧設定とその変更（フィードではNone）
    * @param filter 表示しないレスの条件
    * @param setFilter 条件の変更
    * @param onClose 閉じる処理
    */
  final case class Props(
      settings: Option[(ViewSettings, ViewSettings => Callback)],
      filter: PostFilter,
      setFilter: PostFilter => Callback,
      onClose: Callback
  )

  private def area(label: String, value: String, onChange: String => Callback): VdomElement =
    <.label(
      ^.className := "mt-3 block",
      <.b(label),
      "（1行に1件）",
      <.textarea(
        ^.className := s"block h-24 w-full ${FormStyles.FieldClass}",
        ^.value := value,
        ^.onChange ==> ((event: ReactEventFromTextArea) => onChange(event.target.value))
      )
    )

  /** 編集画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      settings <- useState(props.settings.fold(ViewSettings())(_._1))
      words <- useState(props.filter.words.mkString("\n"))
      muted <- useState(props.filter.muted.mkString("\n"))
    } yield {
      val save = props.settings.fold(Callback.empty)(_._2(settings.value)) >>
        props.setFilter(PostFilter(PostFilter.lines(muted.value), PostFilter.lines(words.value))) >> props.onClose
      val content = <.div(
        if props.settings.isEmpty then EmptyVdom
        else
          ViewSettingsStore.items.toVdomArray(item =>
            <.label(
              ^.key := item.key,
              ^.className := "block py-1",
              <.input(
                ^.`type` := "checkbox",
                ^.checked := item.get(settings.value),
                ^.onChange --> settings.modState(current => item.set(current, !item.get(current)))
              ),
              " ",
              item.label
            )
          )
        ,
        area("NGワード", words.value, words.setState(_)),
        area("ミュートしたID", muted.value, muted.setState(_)),
        <.div(
          ^.className := "mt-3 flex gap-3",
          <.button(^.`type` := "button", ^.className := "border border-[#888] bg-white px-3 py-1", ^.onClick --> save, "変更を保存"),
          <.button(^.`type` := "button", ^.className := "border border-[#888] bg-white px-3 py-1", ^.onClick --> props.onClose, "キャンセル")
        )
      )
      RModal.Component(RModal.Props("閲覧設定", props.onClose, content))
    }
  }
}
