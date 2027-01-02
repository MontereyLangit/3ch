package io._3ch.bbsclient.islands.components.account

import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import io._3ch.bbsclient.model.auth.AuthError
import io._3ch.bbsclient.islands.components.layouts.FormStyles
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 専ブラ連携の画面
  *
  * 発行したトークンの平文は、この画面を表示している間だけ保持する
  */
private[bbsclient] object ClientLinkPanel {
  import AccountUIComponent.{ButtonClass, ConfirmButton, ConfirmProps, NoteClass, dateTime, errorView, help, row, section}

  /**
    * 画面のProps
    *
    * @param siteKey Turnstileのサイトキー
    * @param onNotice 操作の結果を表示する処理
    * @param onExpired 認証切れ時の処理
    */
  final case class Props(siteKey: String, onNotice: String => Callback, onExpired: Callback)

  /**
    * 発行したトークンの表示のProps
    *
    * @param token 発行したトークン
    */
  private final case class IssuedProps(token: IssuedToken)

  /** 発行したトークンとコピーのボタン */
  private final val Issued = ScalaFnComponent[IssuedProps] { props =>
    for {
      message <- useState("")
      input <- useRefToVdom[dom.html.Input]
    } yield {
      val text = props.token.mailText
      // クリップボードを使えないときは、手でコピーできるように選択しておく
      val select = Callback(input.get.runNow().foreach { element =>
        element.focus()
        element.select()
      })
      val copy = Callback {
        Future.delegate(dom.window.navigator.clipboard.writeText(text).toFuture).onComplete { result =>
          (if (result.isSuccess) message.setState("コピーしました。")
           else select >> message.setState("コピーできませんでした。選択した文字列を手でコピーしてください。")).runNow()
        }
      }
      <.div(
        ^.className := "bg-[#fff8f1] p-3",
        VdomAttr("data-issued-token") := "",
        <.p(^.role := "status", <.b("トークンを発行しました")),
        <.p(^.className := NoteClass, "専ブラのメール欄に貼り付けて書き込んでください。閉じると二度と表示できません。ほかの人には見せないでください。"),
        <.div(
          ^.className := "my-2 flex flex-wrap gap-2",
          <.input(
            ^.className := s"min-w-0 flex-1 font-mono ${FormStyles.FieldClass}",
            ^.`type` := "text",
            ^.readOnly := true,
            ^.autoComplete := "off",
            ^.aria.label := "専ブラのメール欄に入れる文字列",
            ^.value := text,
            ^.onFocus ==> ((e: ReactFocusEventFromInput) => Callback(e.target.select()))
          ).withRef(input),
          <.button(^.`type` := "button", ^.className := AccountUIComponent.PrimaryClass, ^.onClick --> copy, "コピー")
        ),
        <.p(^.role := "status", ^.className := "min-h-5 text-xs", message.value),
        <.p(^.className := NoteClass, s"${dateTime(props.token.expiresAt)} までに使わないと無効になります。")
      )
    }
  }

  private def badge(state: ClientTokenState): VdomElement = {
    val color = state match {
      case ClientTokenState.Linked                             => AccountUIComponent.GoodColor
      case ClientTokenState.Unused                             => AccountUIComponent.CautionColor
      case ClientTokenState.Expired | ClientTokenState.Revoked => AccountUIComponent.PlainColor
    }
    <.span(^.className := s"${AccountUIComponent.BadgeClass} $color", AuthText.tokenState(state))
  }

  /** 専ブラ連携の画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      tokens <- Remote.useRemote(() => AuthApi.listTokens(), props.onExpired)
      sessions <- Remote.useRemote(() => AuthApi.listSessions(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
      issued <- useState(Option.empty[IssuedToken])
      turnstile <- useState("")
      attempt <- useState(0)
    } yield {
      // トークンとセッションは一緒に失効するので、両方を読み込み直す
      val reload = tokens.reload >> sessions.reload
      val renewTurnstile = turnstile.setState("") >> attempt.modState(_ + 1)
      val issue = Callback.when(turnstile.value.nonEmpty)(
        request.send(AuthApi.issueToken(turnstile.value), onFailure = renewTurnstile)(token =>
          issued.setState(Some(token)) >> renewTurnstile >> props.onNotice("") >> reload
        )
      )
      val active = tokens.value.fold(0)(_.tokens.count(_.isActive))

      def tokenItem(token: TokenView) = {
        val name = if (token.state == ClientTokenState.Unused) "未使用のトークン" else UserAgentName.of(token.userAgent)
        <.li(
          ^.key := token.id,
          VdomAttr("data-token") := token.id,
          VdomAttr("data-token-state") := token.state.toString.toLowerCase,
          row(
            React.Fragment(
              badge(token.state),
              if (token.userAgent.isEmpty) EmptyVdom
              else <.b(^.className := "ml-2", ^.title := token.userAgent, UserAgentName.of(token.userAgent))
            ),
            token.usedAt.fold(s"${dateTime(token.createdAt)} に発行")(used => s"${dateTime(used)} に連携") +
              (if (token.isActive) s"・${dateTime(token.expiresAt)} まで有効" else "")
          )(
            if (token.isActive)
              ConfirmButton(ConfirmProps(
                "失効",
                if (token.state == ClientTokenState.Linked) "連携した専ブラもログアウトします。失効させますか？" else "失効させますか？",
                request.isBusy,
                request.send(AuthApi.revokeToken(token.id), onFailure = reload)(_ =>
                  issued.modState(_.filter(_.id != token.id)) >> props.onNotice("トークンを失効させました") >> reload
                ),
                s"失効: $name"
              ))
            else EmptyVdom
          )
        )
      }

      def sessionItem(session: SessionView) = {
        val name = UserAgentName.of(session.userAgent)
        <.li(
          ^.key := session.id,
          VdomAttr("data-session") := session.id,
          row(
            <.b(^.title := session.userAgent, name),
            s"${dateTime(session.createdAt)} に連携" + session.lastPosted.fold("")(posted => s"・最終書き込み ${dateTime(posted)}")
          )(
            ConfirmButton(ConfirmProps(
              "ログアウト",
              "トークンも失効します。ログアウトしますか？",
              request.isBusy,
              request.send(AuthApi.revokeSession(session.id, session.isCurrent), onFailure = reload)(_ =>
                props.onNotice(s"$name をログアウトしました") >> reload
              ),
              s"ログアウト: $name"
            ))
          )
        )
      }

      val listClass = "divide-y divide-[#e6ebf0]"
      def loading(error: Option[AuthError]): VdomNode = if (error.isEmpty) <.p(^.className := "p-3", "読み込み中…") else EmptyVdom

      <.div(
        section("トークン" + tokens.value.fold("")(list => s"（$active/${list.limit}）"))(
          issued.value.fold[VdomNode](EmptyVdom)(token => Issued.withKey(token.id)(IssuedProps(token))),
          <.div(
            ^.className := "p-3",
            if (props.siteKey.isEmpty) <.p("現在、トークンを発行できません。")
            else React.Fragment(
              TurnstileWidget.Component.withKey(attempt.value)(TurnstileWidget.Props(props.siteKey, turnstile.setState(_))),
              <.button(
                ^.`type` := "button",
                ^.className := AccountUIComponent.PrimaryClass,
                ^.disabled := request.isBusy || turnstile.value.isEmpty,
                ^.aria.busy := request.isBusy,
                VdomAttr("data-issue-token") := "",
                ^.onClick --> issue,
                if (request.isBusy) "処理中…" else "トークンを発行"
              )
            ),
            if (tokens.value.exists(list => active >= list.limit))
              <.p(
                ^.className := s"mt-2 $NoteClass",
                VdomAttr("data-token-limit") := "",
                "上限のため、発行すると最も古いトークンが失効し、その専ブラもログアウトします"
              )
            else EmptyVdom,
            errorView(request.error),
            errorView(tokens.error)
          ),
          tokens.value.fold[VdomNode](loading(tokens.error)) { list =>
            val (usable, ended) = list.tokens.partition(_.isActive)
            React.Fragment(
              if (usable.isEmpty) EmptyVdom else <.ul(^.className := listClass, usable.toVdomArray(tokenItem)),
              if (ended.isEmpty) EmptyVdom
              else <.details(
                <.summary(^.className := "cursor-pointer px-3 py-2 text-xs", s"使えなくなったトークン（${ended.size}件）"),
                <.ul(^.className := listClass, ended.toVdomArray(tokenItem))
              )
            )
          }
        ),
        section("連携中の専ブラ")(
          sessions.value.fold[VdomNode](loading(sessions.error)) { list =>
            val linked = list.sessions.filter(_.isClient)
            if (linked.isEmpty) <.p(^.className := "p-3", "なし") else <.ul(^.className := listClass, linked.toVdomArray(sessionItem))
          },
          sessions.error.fold[VdomNode](EmptyVdom)(error => <.div(^.className := "px-3", errorView(Some(error))))
        ),
        help(
          <.li("「トークンを発行」を押し、表示された ", <.code("!#"), " で始まる文字列をコピーします。"),
          <.li("専ブラの書き込み画面で、メール（E-mail）欄に貼り付けて書き込みます。"),
          <.li("投稿確認画面が出たら承諾します。専ブラがCookieを保存し、連携が終わります。"),
          <.li("メール欄の文字列を消します。次からはそのまま書き込めます。"),
          <.li("1つのトークンを使えるのは、最初に使った専ブラだけです。専ブラのCookieを消したときは、新しいトークンを発行してください。"),
          <.li(
            <.b("HTTPSに対応していない専ブラは使わないでください。"),
            "通信が暗号化されず、書き込みの内容やトークン、ログイン中のセッションが漏洩するおそれがあります。"
          ),
          tokens.value.fold[VdomNode](EmptyVdom)(list =>
            <.li(s"有効なトークンは${list.limit}個（同じ専ブラでは${list.perUserAgentLimit}個）まで、発行は24時間に10回までです。")
          ),
          sessions.value.fold[VdomNode](EmptyVdom)(list =>
            <.li(s"Webブラウザを含めて${list.limit}件までログインできます。上限を超えると、古いものからログアウトします。")
          )
        )
      )
    }
  }
}
