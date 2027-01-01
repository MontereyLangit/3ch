package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.common.model.federation.FederationOptOut
import io._3ch.common.model.{BoardId, ThreadCommand, ThreadKey}
import io._3ch.common.islands.PostingFormProps
import org.scalajs.dom
import japgolly.scalajs.react.*
import japgolly.scalajs.react.hooks.Hooks
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 書き込みフォーム
  *
  * 板topの新規スレッド作成とスレッドの書き込み欄で共通
  * 入力値・画像アップロード・送信・認証の案内は、それぞれPostingFields、ImgurUpload、PostingSubmit、PostingSignInのHooksが受け持つ
  */
object PostingFormIsland {

  /**
    * 書き込みフォームのIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.common.islands.PostingFormProps]("posting-form")
  @JSExportTopLevel("PostingFormJs", "island-posting-form")
  def postingForm(): IslandExport[PostingFormProps] = IslandExport("PostingFormJs", PostingFormProps.fields)(render)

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
      * 下書きの保存先のキーを作ります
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
      } yield {
        val compact = raw.compact.getOrElse(false)
        val onPosted = Option.when(compact && key.isEmpty)(Callback {
          dom.window.dispatchEvent(new dom.Event(ThreadListIsland.FeedCreated))
          ()
        })
        Props(bbs, raw.time, key, raw.imgurClientId, commands, compact = compact, onPosted = onPosted)
      }
    }
  }

  /** 入力欄とボタンに共通のクラス */
  private val controlClass = "max-w-full border border-[#d6dce3] bg-white px-2.5 py-1 hover:border-[#b9c4d0]"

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

  private def textInput(name: String, value: String, size: Int, setField: (String, String) => Callback, extra: TagMod = TagMod.empty) = {
    <.input(
      ^.className := controlClass,
      ^.`type` := "text",
      ^.name := name,
      ^.size := size,
      ^.value := value,
      ^.onChange ==> ((e: ReactEventFromInput) => setField(name, e.target.value)),
      extra
    )
  }

  private def commandHelper(commands: List[ThreadCommand], fields: PostingFields, toggleCommand: ThreadCommand => Callback) = {
    <.div(
      ^.className := "my-1 flex flex-wrap items-center gap-1 text-xs",
      VdomAttr("data-command-helper") := "",
      <.span("コマンド"),
      commands.toVdomArray { command =>
        val pressed = fields.get(command.field).exists(_.contains(command.text))
        <.button(
          ^.key := command.text,
          ^.className := "cursor-pointer border border-[#d6dce3] bg-white px-2 py-0.5 aria-pressed:border-[#f66] aria-pressed:font-bold",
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

  /** 送信ボタンのクラス */
  private val buttonClass = s"$controlClass cursor-pointer disabled:cursor-wait"

  /** 送信中の送信ボタンの文言 */
  private val PendingLabel = "書き込み中…"

  /**
    * 送信ボタンのProps
    *
    * @param label ボタンの文言
    * @param phase 送信の段階
    * @param resend クッキー確認後の再送ボタンか
    */
  private final case class SubmitButtonProps(label: String, phase: SubmitPhase, resend: Boolean = false)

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
        ^.className := buttonClass,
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

  private def resultView(result: SubmitResult, phase: SubmitPhase): VdomNode = result match {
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
        SubmitButton(SubmitButtonProps("上記を承諾して書き込む", phase, resend = true))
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
      val identityFields = if props.compact then {
        React.Fragment(
          <.label("名前（省略可）：", textInput("FROM", if isAnonymous then "" else fields.from, 24, fields.setField, ^.disabled := isAnonymous)),
          <.label(
            ^.className := "form-option",
            "774",
            <.input(^.`type` := "checkbox", ^.checked := isAnonymous, ^.onChange --> anonymous.setState(Some(!isAnonymous)))
          ),
          if isAnonymous then <.input(^.`type` := "hidden", ^.name := "FROM", ^.value := "") else EmptyVdom,
          <.br(),
          <.label("Etc（省略可）：", textInput("mail", fields.mail, 24, fields.setField)),
          <.label(
            ^.className := "form-option",
            "連合なし",
            <.input(
              ^.`type` := "checkbox",
              ^.checked := FederationOptOut.isRequested(fields.mail),
              ^.onChange --> fields.setField("mail", FederationOptOut.toggle(fields.mail))
            )
          ),
          uploadField
        )
      } else
        React.Fragment(
          <.label("名前：", textInput("FROM", fields.from, 24, fields.setField)),
          <.label(" E-mail：", textInput("mail", fields.mail, 24, fields.setField))
        )

      // 認証のモーダルにもフォームがあるので、モーダルは書き込みフォームの外に置く
      React.Fragment(
        <.form(
          ^.className :=
            (if props.compact then "posting-form feed-form"
             else "posting-form mt-2 mb-3 ml-[2em] text-base [&_label]:inline-block [&_label]:max-w-full max-[660px]:ml-3"),
          ^.acceptCharset := "UTF-8",
          submit.action,
          VdomAttr("data-draft-key") := props.draftKey,
          imgurAttr,
          resultView(submit.result, submit.phase),
          signIn.button,
          <.fieldset(
            ^.className := "m-0 min-w-0 border-0 p-0",
            <.details(
              ^.open := fields.detailsOpen,
              <.summary(if props.compact then "書き込み欄を展開" else "名前・E-mail"),
              identityFields
            ),
            props.threadKey.fold[VdomNode](
              <.label(
                if props.compact then "スレッドタイトル：" else "タイトル：",
                textInput("subject", fields.subject, if props.compact then 70 else 80, fields.setField, ^.required := true)
              )
            )(_ => EmptyVdom),
            SubmitButton(SubmitButtonProps(if props.threadKey.isEmpty then "新規スレッド作成" else "書き込む", submit.phase)),
            if showCommands then commandHelper(props.commands, fields, toggleCommand) else EmptyVdom,
            <.label(
              ^.className := (if props.compact then "message-label end" else "message-label block!"),
              if props.compact then EmptyVdom else <.span("本文"),
              <.textarea(
                ^.className := (if props.compact then "postform" else s"$controlClass block w-full resize-y"),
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
            ),
            if props.compact then EmptyVdom else uploadField,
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
