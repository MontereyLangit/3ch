package io._3ch.bbsclient.islands.components.account

import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 認証・登録とログインの画面
  */
private[bbsclient] object SignInPanel {

  /**
    * 表示するタブ
    *
    * @param label タブの文言
    */
  enum Tab(val label: String) {
    case Register extends Tab("認証・新規登録")
    case Login extends Tab("ログイン")
  }

  /**
    * 認証・登録方法
    */
  private enum Method {
    case ClientId
    case Email
  }

  /**
    * 画面のProps
    *
    * @param auth 認証状態
    * @param initialTab 最初に表示するタブ
    * @param onDone 認証完了時の処理
    */
  final case class Props(auth: AuthState, initialTab: Tab, onDone: Callback)

  /**
    * Client-ID認証のProps
    *
    * @param siteKey Turnstileのサイトキー
    * @param isDisabled 送信ボタンの無効化フラグ
    * @param onDone 認証完了時の処理
    */
  private final case class ClientIdProps(siteKey: String, isDisabled: Boolean, onDone: Callback)

  /** Client-ID認証のフォーム */
  private final val ClientIdForm = ScalaFnComponent[ClientIdProps] { props =>
    for {
      turnstile <- useState("")
      attempt <- useState(0)
      request <- AuthRequest.useAuthRequest(Callback.empty)
    } yield {
      val isReady = !props.isDisabled && turnstile.value.nonEmpty
      val submit = Callback.when(isReady)(
        request.send(
          AuthApi.authenticateClientId(turnstile.value, DeviceFingerprintCollector.collect()),
          onFailure = turnstile.setState("") >> attempt.modState(_ + 1)
        )(_ => props.onDone)
      )
      <.form(
        VdomAttr("data-client-id") := "",
        ^.onSubmit ==> ((e: ReactEventFromHtml) => e.preventDefaultCB >> submit),
        <.p(
          ^.className := AccountUIComponent.NoteClass,
          "このブラウザだけで使えます。ブラウザの変更やバージョンアップでUser-Agentが変わると、認証をやり直すまで使えなくなることがあります。後から正式に登録すると、Lvを引き継げます。"
        ),
        TurnstileWidget.Component.withKey(attempt.value)(TurnstileWidget.Props(props.siteKey, turnstile.setState(_))),
        AccountUIComponent.errorView(request.error),
        <.button(
          ^.`type` := "submit",
          ^.className := AccountUIComponent.PrimaryClass,
          ^.disabled := request.isBusy || !isReady,
          ^.aria.busy := request.isBusy,
          if (request.isBusy) "認証中…" else "認証する"
        )
      )
    }
  }

  /** 認証できないときの案内 */
  private val help = <.details(
    ^.className := "mt-4 border border-[#d6dce3] bg-[#fafafa] px-3 py-2 text-xs",
    <.summary(^.className := "cursor-pointer", "認証できないとき"),
    <.ul(
      ^.className := "ml-5 list-disc",
      <.li("Safari・Chrome・Edge・Firefoxの最新版で開いてください。"),
      <.li("専ブラの内蔵ブラウザやアプリ内のブラウザでは、「ブラウザで開く」を選んでください。"),
      <.li("「PC版サイト」の表示や、User-Agentを変える拡張機能をオフにして、再読み込みしてください。")
    )
  )

  /** 認証・登録とログインの画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      tabId <- useId
      tab <- useState(props.initialTab)
      method <- useState(Method.ClientId)
      agreed <- useState(false)
    } yield {
      val auth = props.auth
      val hasTurnstile = auth.turnstileSiteKey.nonEmpty
      val hasEmail = hasTurnstile && auth.canUseEmail

      def oauth(title: String, suffix: String, isDisabled: Boolean): VdomNode =
        if (auth.providers.isEmpty) EmptyVdom
        else AccountUIComponent.section(title)(<.div(
          ^.className := "p-3",
          <.p(^.className := AccountUIComponent.NoteClass, "端末の情報は取得しません。"),
          OAuthButtons.Component(OAuthButtons.Props(auth.providers, suffix, isLink = false, isDisabled, Callback.empty))
        ))

      def option(value: Method, title: String, note: String) =
        <.label(
          ^.key := value.toString,
          ^.className :=
            s"mb-2 block cursor-pointer rounded-md border p-2 ${if (method.value == value) "border-[#f66]" else "border-[#d6dce3]"}",
          <.input(
            ^.`type` := "radio",
            ^.name := s"$tabId-method",
            ^.value := value.toString,
            ^.checked := method.value == value,
            ^.onChange --> method.setState(value)
          ),
          <.b(^.className := "ml-1", title),
          <.span(^.className := s"block ${AccountUIComponent.NoteClass}", note)
        )

      def register = <.div(
        <.div(
          ^.className := "mb-3 rounded-md border border-[#d6dce3] bg-[#fafafa] p-2 text-xs",
          "投稿の責任は投稿者にあります。他人の権利を侵害する投稿や、法令に反する投稿は禁止です。削除・規制のため、接続情報（IPアドレス・回線・端末）を記録します。法令に基づく開示請求に応じることがあります。",
          <.label(
            ^.className := "mt-2 block cursor-pointer text-sm",
            <.input(
              ^.`type` := "checkbox",
              ^.checked := agreed.value,
              ^.onChange ==> ((e: ReactEventFromInput) => agreed.setState(e.target.checked))
            ),
            " 上記を読み、投稿内容に責任を持つことに同意します"
          )
        ),
        oauth(AuthText.method("oauth"), "で登録", !agreed.value),
        if (!hasTurnstile) EmptyVdom
        else AccountUIComponent.section("認証・登録方法を選ぶ")(<.div(
          ^.className := "p-3",
          if (hasEmail) <.div(
            ^.role := "radiogroup",
            ^.aria.label := "認証・登録方法",
            option(Method.ClientId, AuthText.method("client_id"), "確認欄の操作だけで、この端末から書き込めます。"),
            option(Method.Email, AuthText.method("email"), "ほかの端末からもログインできます。パスワードは使いません。")
          )
          else <.p(<.b(AuthText.method("client_id"))),
          if (hasEmail && method.value == Method.Email)
            EmailForm.Component.withKey("register")(
              EmailForm.Props(EmailForm.Purpose.Register, auth.turnstileSiteKey, !agreed.value, props.onDone, Callback.empty)
            )
          else ClientIdForm(ClientIdProps(auth.turnstileSiteKey, !agreed.value, props.onDone))
        ))
      )

      def login = <.div(
        if (hasEmail)
          EmailForm.Component.withKey("login")(
            EmailForm.Props(EmailForm.Purpose.Login, auth.turnstileSiteKey, isDisabled = false, props.onDone, Callback.empty)
          )
        else EmptyVdom,
        oauth("外部アカウント", "でログイン", isDisabled = false),
        if (!hasEmail && auth.providers.isEmpty) <.p("現在、ログインを受け付けていません。") else EmptyVdom
      )

      // 左右の矢印キーでもタブを移れるようにする
      def onTabKey(e: ReactKeyboardEventFromHtml): Callback =
        Callback.when(e.key == "ArrowLeft" || e.key == "ArrowRight") {
          val next = if (tab.value == Tab.Register) Tab.Login else Tab.Register
          val strip = e.currentTarget
          e.preventDefaultCB >> tab.setState(next) >>
            Callback(Option(strip.querySelector(s"[data-tab='$next']")).collect { case button: org.scalajs.dom.html.Element =>
              button.focus()
            })
        }

      <.div(
        <.div(
          ^.role := "tablist",
          ^.aria.label := "登録・ログイン",
          ^.className := "mb-3 flex gap-4 border-b border-[#d6dce3]",
          ^.onKeyDown ==> onTabKey,
          Tab.values.toVdomArray { value =>
            val selected = tab.value == value
            <.button(
              ^.key := value.toString,
              ^.id := s"$tabId-$value",
              ^.`type` := "button",
              ^.role := "tab",
              VdomAttr("data-tab") := value.toString,
              ^.tabIndex := (if (selected) 0 else -1),
              ^.aria.selected := selected,
              ^.aria.controls := s"$tabId-panel",
              ^.className :=
                (if (selected) "cursor-pointer border-b-2 border-[#f66] pb-1 font-bold" else "cursor-pointer pb-1 text-[#06f]"),
              ^.onClick --> tab.setState(value),
              value.label
            )
          }
        ),
        <.div(
          ^.id := s"$tabId-panel",
          ^.role := "tabpanel",
          ^.aria.labelledBy := s"$tabId-${tab.value}",
          if (tab.value == Tab.Register) register else login
        ),
        help
      )
    }
  }
}
