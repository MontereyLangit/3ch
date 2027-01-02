package io._3ch.bbsclient.islands.components.account

import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * ログイン・セキュリティの画面
  */
private[bbsclient] object SecurityPanel {
  import AccountUIComponent.{ButtonClass, ConfirmButton, ConfirmProps, NoteClass, dateTime, errorView, help, row, section}

  /**
    * 画面のProps
    *
    * @param auth 認証状態
    * @param account 現在のアカウント
    * @param onNotice 操作の結果を表示する処理
    * @param onExpired 認証切れ時の処理
    */
  final case class Props(auth: AuthState, account: AccountView, onNotice: String => Callback, onExpired: Callback)

  /** 登録済みのアカウントのログイン方法 */
  private final val LoginMethods = ScalaFnComponent[Props] { props =>
    for {
      identities <- Remote.useRemote(() => AuthApi.listIdentities(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
      editing <- useState(false)
    } yield {
      val auth = props.auth
      val hasEmail = props.account.hasEmail
      val linked = identities.value.getOrElse(Nil)
      val isLast = !hasEmail && linked.sizeIs <= 1
      section("ログイン方法")(
        row(
          <.b("メールアドレス"),
          if (hasEmail) "登録済" else "未登録"
        )(
          if (auth.canUseEmail)
            <.button(
              ^.`type` := "button",
              ^.className := ButtonClass,
              ^.aria.expanded := editing.value,
              (^.aria.label := (if (hasEmail) "メールアドレスを変更" else "メールアドレスを追加")).when(!editing.value),
              ^.onClick --> editing.modState(!_),
              if (editing.value) "やめる" else if (hasEmail) "変更" else "追加"
            )
          else EmptyVdom
        ),
        if (editing.value)
          <.div(
            ^.className := "p-3",
            EmailForm.Component(EmailForm.Props(
              EmailForm.Purpose.Change,
              auth.turnstileSiteKey,
              isDisabled = false,
              editing.setState(false) >> props.onNotice("メールアドレスを登録しました"),
              props.onExpired
            ))
          )
        else EmptyVdom,
        if (linked.nonEmpty) EmptyVdom
        else row(
          <.b("外部アカウント"),
          if (identities.error.nonEmpty) "" else if (identities.value.isEmpty) "読み込み中…" else "未連携"
        )(EmptyVdom),
        <.ul(
          ^.className := "divide-y divide-[#e6ebf0]",
          linked.toVdomArray { identity =>
            val name = auth.providerName(identity.provider)
            val label = if (identity.username.isEmpty) name else s"$name（${identity.username}）"
            <.li(
              ^.key := identity.id,
              VdomAttr("data-identity") := identity.id,
              row(<.b(label), s"${dateTime(identity.createdAt)} に連携")(
                ConfirmButton(ConfirmProps(
                  "解除",
                  "連携を解除しますか？",
                  request.isBusy || isLast,
                  request.send(AuthApi.unlinkIdentity(identity.id), onFailure = identities.reload)(_ =>
                    props.onNotice(s"$label の連携を解除しました") >> identities.reload
                  ),
                  s"解除: $label"
                ))
              )
            )
          }
        ),
        if (auth.providers.isEmpty && identities.error.isEmpty && request.error.isEmpty && !(isLast && linked.nonEmpty)) EmptyVdom
        else <.div(
          ^.className := "px-3 py-1",
          if (isLast && linked.nonEmpty) <.p(^.className := s"mt-1 $NoteClass", "最後のログイン方法は解除できません") else EmptyVdom,
          errorView(identities.error),
          errorView(request.error),
          if (auth.providers.isEmpty) EmptyVdom
          else OAuthButtons.Component(OAuthButtons.Props(auth.providers, "を追加", isLink = true, isDisabled = false, props.onExpired))
        )
      )
    }
  }

  /** ログイン中の端末とログアウト */
  private final val Sessions = ScalaFnComponent[Props] { props =>
    for {
      sessions <- Remote.useRemote(() => AuthApi.listSessions(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
    } yield section("ログイン中の端末" + sessions.value.fold("")(list => s"（${list.sessions.size}/${list.limit}）"))(
      if (sessions.error.isEmpty && sessions.value.isEmpty) <.p(^.className := "p-3", "読み込み中…") else EmptyVdom,
      <.ul(
        ^.className := "divide-y divide-[#e6ebf0]",
        sessions.value.fold(Nil)(_.sessions).toVdomArray { session =>
          val name = UserAgentName.of(session.userAgent)
          <.li(
            ^.key := session.id,
            VdomAttr("data-session") := session.id,
            row(
              React.Fragment(
                <.b(^.title := session.userAgent, name),
                if (session.isClient)
                  <.span(^.className := s"ml-2 ${AccountUIComponent.BadgeClass} ${AccountUIComponent.PlainColor}", "専ブラ")
                else EmptyVdom,
                if (session.isCurrent)
                  <.span(^.className := s"ml-2 ${AccountUIComponent.BadgeClass} ${AccountUIComponent.GoodColor}", "この端末")
                else EmptyVdom
              ),
              s"${dateTime(session.createdAt)} にログイン" + session.lastPosted.fold("")(posted => s"・最終書き込み ${dateTime(posted)}")
            )(
              if (session.isCurrent) EmptyVdom
              else ConfirmButton(ConfirmProps(
                "ログアウト",
                if (session.isClient) "専ブラトークンも失効します。ログアウトしますか？" else "ログアウトしますか？",
                request.isBusy,
                request.send(AuthApi.revokeSession(session.id, isCurrent = false), onFailure = sessions.reload)(_ =>
                  props.onNotice(s"$name をログアウトしました") >> sessions.reload
                ),
                s"ログアウト: $name"
              ))
            )
          )
        }
      ),
      <.div(
        ^.className := "p-3",
        errorView(sessions.error),
        errorView(request.error),
        <.div(
          ^.className := "flex flex-wrap gap-2",
          <.button(
            ^.`type` := "button",
            ^.className := ButtonClass,
            ^.disabled := request.isBusy,
            VdomAttr("data-logout") := "",
            ^.onClick --> request.send(AuthApi.logout(all = false))(_ => props.onNotice("ログアウトしました")),
            "この端末からログアウト"
          ),
          ConfirmButton(ConfirmProps(
            "すべての端末からログアウト",
            "専ブラも含めてログアウトし、専ブラトークンもすべて失効します。よろしいですか？",
            request.isBusy,
            request.send(AuthApi.logout(all = true))(_ => props.onNotice("すべての端末からログアウトしました")),
            "すべての端末からログアウト"
          ))
        )
      )
    )
  }

  /** ログイン・セキュリティの画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    <.div(
      if (props.account.isRegistered) LoginMethods(props)
      else section("ログイン方法")(row(<.b(AuthText.method(props.account.method)), "本登録すると、ほかの端末からもログインできます")(EmptyVdom)),
      Sessions(props),
      help(
        if (props.account.isRegistered) <.li("最後のログイン方法を解除するには、先に別のログイン方法を追加してください。") else EmptyVdom,
        <.li("ログインできる端末の数には、専ブラも含みます。上限を超えると、古いものからログアウトします。"),
        <.li("覚えのない端末があれば、その端末をログアウトしてください。")
      )
    )
  }
}
