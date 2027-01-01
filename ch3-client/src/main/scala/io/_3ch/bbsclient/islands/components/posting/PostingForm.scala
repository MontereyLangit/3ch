package io._3ch.bbsclient.islands.components.posting

import io._3ch.common.model.federation.FederationOptOut
import io._3ch.common.model.{BoardId, ThreadCommand, ThreadKey}
import io._3ch.common.islands.PostingFormProps
import org.scalajs.dom
import io._3ch.common.components.FormStyles
import japgolly.scalajs.react.*
import japgolly.scalajs.react.hooks.Hooks
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 書き込みフォーム
  *
  * 板topの新規スレッド作成とスレッドの書き込み欄で共通
  * 入力値・画像アップロード・送信・認証の案内は、それぞれPostingFields、ImgurUpload、PostingSubmit、PostingSignInのHooksが受け持つ
  */
private[islands] object PostingForm {

  /**
    * 書き込みフォームのProps
    *
    * @param bbs 板ID
    * @param time 投稿フォームのtimeに入れる値
    * @param threadKey スレキー（新規スレッドの作成ではNone）
    * @param imgurClientId ImgurのクライアントID
    * @param commands スレ立てで選べるコマンド
    * @param compact フィードの簡易書き込み欄かどうか
    * @param onPosted 成功後に画面遷移せず表示を更新する処理
    * @param composer 本文へ追記して入力欄に移る処理の置き場所。返信と引用の操作から呼ぶ
    * @param messageLabel 本文欄の読み上げ用の名称
    */
  final case class Props(
      bbs: BoardId,
      time: String,
      threadKey: Option[ThreadKey],
      imgurClientId: String,
      commands: List[ThreadCommand],
      compact: Boolean = false,
      onPosted: Option[Callback] = None,
      composer: Option[Hooks.UseRef[String => Callback]] = None,
      messageLabel: String = "本文"
  ) {

    /**
      * 下書きの保存キーを返します
      *
      * 新規スレッドの作成では、スレキーの代わりに new を使う
      *
      * @return 板名とスレキーをつないだキー
      */
    def draftKey: String = s"${bbs.value}/${threadKey.fold("new")(_.value.toString)}"
  }

  /**
    * [[Props]]の変換
    */
  object Props {

    /**
      * islandのpropsを検証して変換します
      *
      * 板名かスレキーが不正なら None
      *
      * @param raw islandのprops
      * @return 書き込みフォームのProps
      */
    def fromJs(raw: PostingFormProps): Option[Props] = {
      val threadKey = raw.threadKey.toOption.map(ThreadKey.parse(_).toOption)
      val commands = raw.commands.toList.map(c => ThreadCommand(c.text, c.label, c.field, c.description))
      for {
        bbs <- BoardId.create(raw.bbs).toOption
        key <- threadKey.fold[Option[Option[ThreadKey]]](Option(None))(_.map(Option(_)))
      } yield Props(bbs, raw.time, key, raw.imgurClientId, commands)
    }
  }

  /**
    * フィードの入力欄のクラス
    *
    * 背景になじむように、枠と背景を付けず、区切りの線だけを引く
    */
  private val compactFieldClass =
    "border-b border-[#0000001f] bg-transparent py-1.5 text-[16px] focus:border-[#1d9bf0] focus:outline-none disabled:opacity-50"

  /** フィードの送信ボタンのクラス */
  private val compactSubmitClass =
    "rounded-full bg-[#1d9bf0] px-4 py-1 font-bold text-white hover:bg-[#1a8cd8] disabled:cursor-wait disabled:opacity-50"

  /** フィードのチェックボックスのラベルのクラス */
  private val optionClass = "inline-flex items-center gap-1 text-[#666]"

  private def fieldClass(compact: Boolean): String = if compact then compactFieldClass else s"${FormStyles.FieldClass} text-[16px]"

  private def submitClass(compact: Boolean): String = if compact then compactSubmitClass else FormStyles.SubmitClass

  private def removeFirst(value: String, target: String): String = {
    val index = value.indexOf(target)
    if index < 0 then value else s"${value.substring(0, index)}${value.substring(index + target.length)}"
  }

  private def toggledValue(command: ThreadCommand, current: String): String = {
    val text = command.text
    if command.field == "MESSAGE" then {
      if current.contains(text) then removeFirst(removeFirst(current, s"$text\n"), text) else s"$text\n$current"
    } else if current.contains(text) then {
      removeFirst(current, text).replaceAll("\\s+", " ").trim
    } else if current == "" || current.last.isWhitespace then {
      s"$current$text"
    } else {
      s"$current $text"
    }
  }

  /**
    * 1行の入力欄を返します
    *
    * @param name 送信する項目名
    * @param label 入力欄の案内
    * @param value 入力値
    * @param css クラス
    * @param setField 入力値の変更
    * @param extra 追加の属性
    * @return 入力欄
    */
  private def textInput(
      name: String,
      label: String,
      value: String,
      css: String,
      setField: (String, String) => Callback,
      extra: TagMod = TagMod.empty
  ): VdomElement =
    <.input(
      ^.className := css,
      ^.`type` := "text",
      ^.name := name,
      ^.placeholder := label,
      ^.aria.label := label,
      ^.value := value,
      ^.onChange ==> ((e: ReactEventFromInput) => setField(name, e.target.value)),
      extra
    )

  private def commandHelper(commands: List[ThreadCommand], fields: PostingFields, toggleCommand: ThreadCommand => Callback) = {
    <.div(
      ^.className := "my-1 flex flex-wrap items-center gap-1 text-xs",
      VdomAttr("data-command-helper") := "",
      <.span("コマンド"),
      commands.toVdomArray { command =>
        val pressed = fields.get(command.field).exists(_.contains(command.text))
        <.button(
          ^.key := command.text,
          ^.className :=
            "cursor-pointer rounded-[4px] border border-[#d1d1d1] px-2 py-0.5 aria-pressed:border-[#f66] aria-pressed:font-bold",
          ^.`type` := "button",
          ^.title := command.description,
          VdomAttr("aria-pressed") := pressed.toString,
          VdomAttr("data-command") := command.text,
          VdomAttr("data-command-field") := command.field,
          ^.onClick --> toggleCommand(command),
          command.label
        )
      }
    )
  }

  private def imgurUpload(upload: ImgurUpload) = {
    <.div(
      ^.className := "my-1 text-xs",
      <.label(
        "画像：",
        <.input(
          ^.key := upload.fileKey,
          ^.`type` := "file",
          ^.accept := "image/*",
          VdomAttr("data-imgur-upload") := "",
          ^.onChange ==> upload.chooseFile
        )
      ),
      <.span(^.className := "ml-2", VdomAttr("data-imgur-status") := "", VdomAttr("aria-live") := "polite", upload.status)
    )
  }

  /** 送信中の送信ボタンの文言 */
  private val PendingLabel = "書き込み中…"

  /**
    * 送信ボタンのProps
    *
    * @param label ボタンの文言
    * @param phase 送信の段階
    * @param css クラス
    * @param resend クッキー確認後の再送ボタンか
    */
  private final case class SubmitButtonProps(label: String, phase: SubmitPhase, css: String, resend: Boolean = false)

  /**
    * 送信中・移動中の文言を返します
    *
    * どちらでもなければ None
    *
    * @param pending useFormStatus の送信中か
    * @param phase 送信の段階
    * @return 送信ボタンに出す文言
    */
  private def busyLabel(pending: Boolean, phase: SubmitPhase): Option[String] = {
    Option.when(pending || phase == SubmitPhase.Leaving)(PendingLabel)
  }

  /**
    * 書き込む/新規スレッド作成/再送の submit ボタン
    *
    * 送信中・移動中は文言を PendingLabel にして押せなくし、aria-busy を付ける
    * 再送ボタンでなければ、支援技術向けに状態を role="status" で読み上げる
    * autocomplete="off" は Firefox が履歴移動で disabled を復元しないようにするため（button には仕様外だが意図して付ける）
    * useFormStatus は form の子でないと効かないため、独立したコンポーネントにする
    */
  private final val SubmitButton = ScalaFnComponent[SubmitButtonProps] { props =>
    for {
      status <- useFormStatus
    } yield {
      val busy = busyLabel(status.pending, props.phase)
      val button = <.button(
        ^.className := props.css,
        ^.`type` := "submit",
        ^.name := "submit",
        ^.value := "書き込む",
        ^.disabled := busy.isDefined,
        ^.aria.busy := busy.isDefined,
        ^.autoComplete := "off",
        (VdomAttr("data-cookie-resend") := "").when(props.resend),
        busy.getOrElse(props.label)
      )
      if props.resend then button
      else React.Fragment(button, <.span(^.className := "sr-only", ^.role := "status", busy.getOrElse("")))
    }
  }

  private def resultView(result: SubmitResult, phase: SubmitPhase, css: String): VdomNode = result match {
    case SubmitResult.Idle           => EmptyVdom
    case SubmitResult.Error(message) =>
      <.p(
        ^.className := "my-1 whitespace-pre-wrap font-bold text-[#f00]",
        VdomAttr("data-post-result") := "error",
        ^.role := "alert",
        message
      )
    case SubmitResult.Unknown(message) =>
      <.p(
        ^.className := "my-1 whitespace-pre-wrap font-bold text-[#f00]",
        VdomAttr("data-post-result") := "unknown",
        ^.role := "alert",
        message
      )
    case SubmitResult.Cookie(summary, terms) =>
      <.div(
        ^.className := "my-1 text-xs text-black",
        VdomAttr("data-post-result") := "cookie",
        <.p(^.className := "m-0 whitespace-pre-wrap", summary),
        <.p(^.className := "my-2 whitespace-pre-wrap", terms),
        SubmitButton(SubmitButtonProps("上記を承諾して書き込む", phase, css, resend = true))
      )
  }

  private def appendLink(message: String, url: String): String = {
    val separator = if message != "" && !message.endsWith("\n") then "\n" else ""
    s"$message$separator$url"
  }

  /** 書き込みフォームの描画コンポーネント */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      fields <- PostingFields.usePostingFields(props)
      upload <- ImgurUpload.useImgurUpload(props.imgurClientId, url => fields.modMessage(appendLink(_, url)))
      submit <- PostingSubmit.usePostingSubmit(props, fields, upload)
      signIn <- PostingSignIn.usePostingSignIn(submit.result)
      anonymous <- useState(Option.empty[Boolean])
      input <- useRefToVdom[dom.html.TextArea]
      _ <- useLayoutEffect(Callback {
        props.composer.foreach(_.value =
          (text: String) => fields.modMessage(appendLink(_, text)) >> Callback(input.get.runNow().foreach(_.focus()))
        )
      })
    } yield {
      def toggleCommand(command: ThreadCommand): Callback = {
        fields.get(command.field) match {
          case Some(current) if command.text != "" => fields.setField(command.field, toggledValue(command, current))
          case _                                   => Callback.empty
        }
      }

      val imgurAttr = if props.imgurClientId.nonEmpty then VdomAttr("data-imgur-client-id") := props.imgurClientId else TagMod.empty
      val showCommands = props.threadKey.isEmpty && props.commands.nonEmpty

      val isAnonymous = anonymous.value.getOrElse(fields.from.isEmpty)
      val uploadField = if props.imgurClientId.nonEmpty then imgurUpload(upload) else EmptyVdom
      val inputClass = fieldClass(props.compact)
      val identityFields = if props.compact then {
        <.div(
          ^.className := "flex flex-wrap items-center gap-x-3 gap-y-1.5",
          textInput(
            "FROM",
            "名前（省略可）",
            if isAnonymous then "" else fields.from,
            s"$inputClass min-w-0 flex-1 basis-40",
            fields.setField,
            ^.disabled := isAnonymous
          ),
          <.label(
            ^.className := optionClass,
            <.input(^.`type` := "checkbox", ^.checked := isAnonymous, ^.onChange --> anonymous.setState(Some(!isAnonymous))),
            "774"
          ),
          if isAnonymous then <.input(^.`type` := "hidden", ^.name := "FROM", ^.value := "") else EmptyVdom,
          textInput("mail", "Etc（省略可）", fields.mail, s"$inputClass min-w-0 flex-1 basis-40", fields.setField),
          <.label(
            ^.className := optionClass,
            <.input(
              ^.`type` := "checkbox",
              ^.checked := FederationOptOut.isRequested(fields.mail),
              ^.onChange --> fields.setField("mail", FederationOptOut.toggle(fields.mail))
            ),
            "連合なし"
          ),
          uploadField
        )
      } else
        <.div(
          ^.className := "mt-1 flex flex-wrap gap-1.5",
          textInput("FROM", "名前", fields.from, s"$inputClass min-w-0 flex-1 basis-40", fields.setField),
          textInput("mail", "E-mail", fields.mail, s"$inputClass min-w-0 flex-1 basis-40", fields.setField)
        )
      val subject = props.threadKey.fold[VdomNode](
        textInput("subject", "スレッドタイトル", fields.subject, s"$inputClass block w-full", fields.setField, ^.required := true)
      )(_ => EmptyVdom)
      val submitLabel = if props.threadKey.isEmpty then "新規スレッド作成" else "書き込む"
      // 名前などの欄を開いても、送信ボタンは右端に置く
      val controls = <.div(
        ^.className := "flex items-start gap-2",
        <.details(
          ^.className := "min-w-0 flex-1 py-1",
          ^.open := fields.detailsOpen,
          <.summary(if props.compact then TagMod(^.className := "text-[#666]", "書き込み欄を展開") else "名前・E-mail"),
          identityFields
        ),
        SubmitButton(SubmitButtonProps(submitLabel, submit.phase, submitClass(props.compact)))
      )
      val message = <.textarea(
        ^.className := s"$inputClass block w-full resize-y ${
            if !props.compact then ""
            else if props.threadKey.isEmpty then "min-h-[76px] field-sizing-content max-h-[50dvh]"
            else "min-h-10 field-sizing-content max-h-[50dvh]"
          }",
        ^.aria.label := props.messageLabel,
        ^.name := "MESSAGE",
        ^.rows := (if !props.compact then 8 else if props.threadKey.isEmpty then 3 else 1),
        ^.placeholder := "書き込む…（Shift+Enterで送信）",
        ^.onKeyDown ==> { (event: ReactKeyboardEventFromHtml) =>
          if event.key == "Enter" && event.shiftKey && !event.repeat && event.keyCode != 229 then {
            val form = event.currentTarget.closest("form")
            event.preventDefaultCB >> Callback { form.asInstanceOf[scala.scalajs.js.Dynamic].requestSubmit(); () }
          } else Callback.empty
        },
        ^.cols := 80,
        ^.required := true,
        ^.value := fields.message,
        ^.onChange ==> ((e: ReactEventFromTextArea) => fields.setField("MESSAGE", e.target.value))
      ).withRef(input)
      val commands = if showCommands then commandHelper(props.commands, fields, toggleCommand) else EmptyVdom

      // 認証のモーダルにもフォームがあるので、モーダルは書き込みフォームの外に置く
      React.Fragment(
        <.form(
          ^.className :=
            (if props.compact then "posting-form feed-form mt-[5px] text-[14px]"
             else "posting-form mt-2 mb-3 max-w-[42em] text-[14px]"),
          ^.acceptCharset := "UTF-8",
          submit.action,
          VdomAttr("data-draft-key") := props.draftKey,
          imgurAttr,
          resultView(submit.result, submit.phase, submitClass(props.compact)),
          signIn.button,
          <.fieldset(
            ^.className := "flex min-w-0 flex-col gap-1.5",
            if props.compact then React.Fragment(subject, commands, message, controls)
            else React.Fragment(controls, subject, commands, message, uploadField),
            <.input(^.`type` := "hidden", ^.name := "bbs", ^.value := props.bbs.value),
            <.input(^.`type` := "hidden", ^.name := "time", ^.value := props.time),
            props.threadKey.map(_.value.toString).toVdomArray(key =>
              <.input(^.key := key, ^.`type` := "hidden", ^.name := "key", ^.value := key)
            )
          )
        ),
        signIn.dialog
      )
    }
  }

  /**
    * 検証済みの props を [[Props]] へ変換して描画します
    *
    * 変換できない値なら何も描画しない
    *
    * @param raw islandのprops
    * @return 書き込みフォーム
    */
  def render(raw: PostingFormProps): VdomNode = Props.fromJs(raw).fold[VdomNode](EmptyVdom)(Component(_))
}
