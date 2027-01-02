package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.api.AuthApi
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * メールの確認コードを使う手続きのフォーム
  *
  * 確認コードを要求し、届いたコードを入力して終える
  */
private[bbsclient] object EmailForm {

  /**
    * 手続きの種類
    */
  enum Purpose {

    /**
      * IDとメールアドレスでの登録
      *
      * Client-ID認証済みなら正式登録になる
      */
    case Register

    /**
      * IDとメールアドレスでのログイン
      */
    case Login

    /**
      * メールアドレスの追加か変更
      */
    case Change
  }

  /**
    * フォームのProps
    *
    * @param purpose 手続きの種類
    * @param siteKey Turnstileのサイトキー
    * @param isDisabled 送信ボタンの無効化フラグ
    * @param onDone 手続き完了時の処理
    * @param onExpired 認証切れ時の処理
    */
  final case class Props(purpose: Purpose, siteKey: String, isDisabled: Boolean, onDone: Callback, onExpired: Callback)

  /**
    * 確認コードの桁数
    *
    * サーバーの OneTimeCode と同じ
    */
  private val CodeLength = 8

  /**
    * 入力の状態
    *
    * handle は確認コードを要求するまで None
    * attempt が変わるたびに、Turnstileを作り直す
    *
    * @param username ユーザーID
    * @param email メールアドレス
    * @param code 確認コード
    * @param handle 確認コードの要求で受け取った値
    * @param turnstile Turnstileのトークン
    * @param attempt 送信した回数
    */
  private final case class Values(username: String, email: String, code: String, handle: Option[String], turnstile: String, attempt: Int)

  /** メールの確認コードを使う手続きのフォーム */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      values <- useState(Values("", "", "", None, "", 0))
      request <- AuthRequest.useAuthRequest(props.onExpired)
    } yield {
      val input = values.value
      val needsUsername = props.purpose != Purpose.Change
      val needsTurnstile = props.purpose != Purpose.Change
      val usernameProblem = if (needsUsername) AuthText.usernameProblem(input.username) else None
      val emailProblem = AuthText.emailProblem(input.email)
      val isReady = !props.isDisabled && usernameProblem.isEmpty && emailProblem.isEmpty && (!needsTurnstile || input.turnstile.nonEmpty)
      // Turnstileのトークンは一度しか使えない
      val renewTurnstile = values.modState(state => state.copy(turnstile = "", attempt = state.attempt + 1))

      def requestCode: Callback = Callback.when(isReady)(
        request.send(
          props.purpose match {
            case Purpose.Register =>
              AuthApi.requestRegister(input.username, input.email.trim, input.turnstile, DeviceFingerprintCollector.collect())
            case Purpose.Login  => AuthApi.requestLogin(input.username, input.email.trim, input.turnstile)
            case Purpose.Change => AuthApi.requestEmailChange(input.email.trim)
          },
          onFailure = renewTurnstile
        )(handle => renewTurnstile >> values.modState(_.copy(handle = Some(handle), code = "")))
      )

      def verify(handle: String): Callback =
        Callback.when(input.code.sizeIs == CodeLength)(request.send(AuthApi.verifyEmail(handle, input.code))(_ => props.onDone))

      input.handle match {
        case Some(handle) =>
          <.form(
            ^.key := "code",
            VdomAttr("data-email-code") := "",
            ^.onSubmit ==> ((e: ReactEventFromHtml) => e.preventDefaultCB >> verify(handle)),
            <.p(^.role := "status", ^.className := "mb-2", s"入力した内容が正しければ、${input.email.trim} に確認コードが届きます。10分以内に入力してください。"),
            AccountUIComponent.Field(AccountUIComponent.FieldProps(
              "確認コード",
              s"メールに書かれた数字${CodeLength}桁。届かないときは、迷惑メールのフォルダと、入力したIDとメールアドレスを確認してください。",
              "text",
              "one-time-code",
              input.code,
              None,
              value => values.modState(_.copy(code = AuthText.normalizeCode(value).take(CodeLength))),
              isNumeric = true
            )),
            AccountUIComponent.errorView(request.error),
            <.div(
              ^.className := "flex flex-wrap items-center gap-3",
              <.button(
                ^.`type` := "submit",
                ^.className := AccountUIComponent.PrimaryClass,
                ^.disabled := request.isBusy || input.code.sizeIs != CodeLength,
                ^.aria.busy := request.isBusy,
                if (request.isBusy) "確認中…" else "確認する"
              ),
              <.button(
                ^.`type` := "button",
                ^.className := AccountUIComponent.LinkClass,
                ^.disabled := request.isBusy,
                ^.onClick --> (request.fail(None) >> values.modState(_.copy(handle = None, code = ""))),
                "入力し直す・コードを送り直す"
              )
            )
          )
        case None =>
          <.form(
            ^.key := "request",
            VdomAttr("data-email-request") := props.purpose.toString.toLowerCase,
            ^.onSubmit ==> ((e: ReactEventFromHtml) => e.preventDefaultCB >> requestCode),
            if (needsUsername)
              AccountUIComponent.Field(AccountUIComponent.FieldProps(
                "ユーザーID",
                "半角の英小文字・数字・_ の3〜16文字",
                "text",
                "username",
                input.username,
                usernameProblem,
                value => values.modState(_.copy(username = value))
              ))
            else EmptyVdom,
            AccountUIComponent.Field(AccountUIComponent.FieldProps(
              if (props.purpose == Purpose.Change) "新しいメールアドレス" else "メールアドレス",
              if (props.purpose == Purpose.Login) "登録したメールアドレス" else "確認コードを送ります。公開されません。",
              "email",
              "email",
              input.email,
              emailProblem,
              value => values.modState(_.copy(email = value))
            )),
            if (needsTurnstile)
              TurnstileWidget.Component.withKey(input.attempt)(
                TurnstileWidget.Props(props.siteKey, token => values.modState(_.copy(turnstile = token)))
              )
            else EmptyVdom,
            AccountUIComponent.errorView(request.error),
            <.button(
              ^.`type` := "submit",
              ^.className := AccountUIComponent.PrimaryClass,
              ^.disabled := request.isBusy || !isReady,
              ^.aria.busy := request.isBusy,
              if (request.isBusy) "送信中…" else "確認コードを送る"
            )
          )
      }
    }
  }
}
