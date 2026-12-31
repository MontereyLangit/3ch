package io._3ch.bbsclient.account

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
  import AccountUi.{ButtonClass, ConfirmButton, ConfirmProps, NoteClass, dateTime, errorView, section}

  /**
    * 画面のProps
    *
    * @param siteKey Turnstileのサイトキー
    * @param onNotice 操作の結果を表示する処理
    * @param onExpired 認証が切れていたときの処理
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
        ^.className := "my-3 border-2 border-[#f66] bg-[#fff8f1] p-3",
        VdomAttr("data-issued-token") := "",
        <.p(^.role := "status", <.b("トークンを発行しました。今だけ表示します。")),
        <.p(^.className := NoteClass, "閉じると二度と表示できません。ほかの人に見せないでください。"),
        <.div(
          ^.className := "my-2 flex flex-wrap gap-2",
          <.input(
            ^.className := "min-w-0 flex-1 border border-[#888] bg-white px-2 py-1 font-mono",
            ^.`type` := "text",
            ^.readOnly := true,
            ^.autoComplete := "off",
            ^.aria.label := "専ブラのメール欄に入れる文字列",
            ^.value := text,
            ^.onFocus ==> ((e: ReactFocusEventFromInput) => Callback(e.target.select()))
          ).withRef(input),
          <.button(^.`type` := "button", ^.className := AccountUi.PrimaryClass, ^.onClick --> copy, "コピー")
        ),
        <.p(^.role := "status", ^.className := "min-h-5", message.value),
        <.p(^.className := NoteClass, s"${dateTime(props.token.expiresAt)} までに使わないと無効になります。")
      )
    }
  }

  /** 専ブラでの使い方の区画 */
  private val guide = section("専ブラでの使い方")(
    <.ol(
      ^.className := "ml-5 list-decimal",
      <.li("「トークンを発行する」を押し、表示された ", <.code("!#"), " で始まる文字列をコピーします。"),
      <.li("専ブラの書き込み画面で、メール（E-mail）欄に貼り付けて書き込みます。"),
      <.li("投稿確認画面が出たら、内容を確かめて承諾します。専ブラがCookieを保存し、連携が終わります。"),
      <.li("メール欄の文字列を消します。次からはそのまま書き込めます。")
    ),
    <.p(^.className := s"mt-2 $NoteClass", "1つのトークンを使えるのは、最初に使った専ブラだけです。専ブラのCookieを消したときは、新しいトークンを発行してください。")
  )

  private def badge(state: TokenState): VdomElement = {
    val color = state match {
      case TokenState.Linked                       => "border-[#b5dfc3] bg-[#e7f5ec] text-[#1a7f37]"
      case TokenState.Unused                       => "border-[#e6c98a] bg-[#fff8e6] text-[#8a5a00]"
      case TokenState.Expired | TokenState.Revoked => "border-[#d6dce3] bg-[#f4f6f8] text-[#5f6b77]"
    }
    <.span(^.className := s"border px-1.5 text-xs $color", AuthText.tokenState(state))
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
        val name = if (token.state == TokenState.Unused) "未使用のトークン" else UserAgentName.of(token.userAgent)
        <.li(
          ^.key := token.id,
          VdomAttr("data-token") := token.id,
          VdomAttr("data-token-state") := token.state.toString.toLowerCase,
          ^.className := "flex flex-wrap items-center justify-between gap-2 border-b border-[#eee] py-2",
          <.span(
            ^.className := "min-w-0 wrap-anywhere",
            badge(token.state),
            if (token.userAgent.nonEmpty) <.b(^.className := "ml-2", ^.title := token.userAgent, UserAgentName.of(token.userAgent))
            else EmptyVdom,
            <.span(
              ^.className := s"block $NoteClass",
              s"${dateTime(token.createdAt)} に発行",
              token.usedAt.fold("")(used => s"・${dateTime(used)} に連携"),
              if (token.isActive) s"・有効期限 ${dateTime(token.expiresAt)}" else ""
            )
          ),
          if (token.isActive)
            ConfirmButton(ConfirmProps(
              "失効させる",
              if (token.state == TokenState.Linked) "連携した専ブラもログアウトします。失効させますか？" else "失効させますか？",
              request.isBusy,
              request.send(AuthApi.revokeToken(token.id), onFailure = reload)(_ =>
                issued.modState(_.filter(_.id != token.id)) >> props.onNotice("トークンを失効させました。") >> reload
              ),
              s"失効させる: $name"
            ))
          else EmptyVdom
        )
      }

      def sessionItem(session: SessionView) = {
        val name = UserAgentName.of(session.userAgent)
        <.li(
          ^.key := session.id,
          VdomAttr("data-session") := session.id,
          ^.className := "flex flex-wrap items-center justify-between gap-2 border-b border-[#eee] py-2",
          <.span(
            ^.className := "min-w-0 wrap-anywhere",
            <.b(^.title := session.userAgent, name),
            <.span(
              ^.className := s"block $NoteClass",
              s"${dateTime(session.createdAt)} に連携・有効期限 ${dateTime(session.expiresAt)}",
              session.lastPosted.fold("")(posted => s"・最終書き込み ${dateTime(posted)}")
            )
          ),
          ConfirmButton(ConfirmProps(
            "ログアウト",
            "トークンも失効します。ログアウトしますか？",
            request.isBusy,
            request.send(AuthApi.revokeSession(session.id, session.isCurrent), onFailure = reload)(_ =>
              props.onNotice(s"$name をログアウトしました。") >> reload
            ),
            s"ログアウト: $name"
          ))
        )
      }

      <.div(
        section("トークンの発行")(
          <.p("専ブラから書き込むときの認証に使うトークンを発行します。"),
          tokens.value.fold[VdomNode](EmptyVdom)(list =>
            <.p(
              ^.className := NoteClass,
              VdomAttr("data-token-limit") := "",
              s"有効なトークン ${active} / ${list.limit}個（同じ専ブラでは${list.perUserAgentLimit}個まで）。発行は24時間に10回までです。",
              if (active >= list.limit) " 上限に達しているので、発行すると最も古いトークンが失効し、その専ブラもログアウトします。" else ""
            )
          ),
          issued.value.fold[VdomNode](EmptyVdom)(token => Issued.withKey(token.id)(IssuedProps(token))),
          if (props.siteKey.isEmpty) <.p("現在、トークンを発行できません。")
          else React.Fragment(
            TurnstileWidget.Component.withKey(attempt.value)(TurnstileWidget.Props(props.siteKey, turnstile.setState(_))),
            <.button(
              ^.`type` := "button",
              ^.className := AccountUi.PrimaryClass,
              ^.disabled := request.isBusy || turnstile.value.isEmpty,
              ^.aria.busy := request.isBusy,
              VdomAttr("data-issue-token") := "",
              ^.onClick --> issue,
              if (request.isBusy) "処理中…" else "トークンを発行する"
            )
          ),
          errorView(request.error)
        ),
        section("発行済みのトークン")(
          errorView(tokens.error),
          tokens.value.fold[VdomNode](if (tokens.error.isEmpty) <.p("読み込み中…") else EmptyVdom) { list =>
            val (usable, ended) = list.tokens.partition(_.isActive)
            React.Fragment(
              if (usable.isEmpty) <.p(^.className := NoteClass, "有効なトークンはありません。") else <.ul(usable.toVdomArray(tokenItem)),
              if (ended.isEmpty) EmptyVdom
              else <.details(
                ^.className := "mt-2",
                <.summary(^.className := "cursor-pointer", s"使えなくなったトークン（${ended.size}件）"),
                <.ul(ended.toVdomArray(tokenItem))
              )
            )
          }
        ),
        section("連携中の専ブラ")(
          errorView(sessions.error),
          sessions.value.fold[VdomNode](if (sessions.error.isEmpty) <.p("読み込み中…") else EmptyVdom) { list =>
            val linked = list.sessions.filter(_.isClient)
            React.Fragment(
              if (linked.isEmpty) <.p(^.className := NoteClass, "連携中の専ブラはありません。") else <.ul(linked.toVdomArray(sessionItem)),
              <.p(
                ^.className := s"mt-2 $NoteClass",
                s"Webブラウザを含めて同時に${list.limit}件までログインできます。上限を超えると、古いものからログアウトします。"
              )
            )
          }
        ),
        guide
      )
    }
  }
}
