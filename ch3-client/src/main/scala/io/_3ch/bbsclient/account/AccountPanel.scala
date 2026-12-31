package io._3ch.bbsclient.account

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * アカウント管理の画面
  */
private[bbsclient] object AccountPanel {
  import AccountUi.{ButtonClass, ConfirmButton, ConfirmProps, NoteClass, dateTime, errorView, section}

  /**
    * 画面のProps
    *
    * @param auth 認証の状態
    * @param account 今のアカウント
    * @param suggestedUsername ユーザーIDの候補
    * @param onNotice 操作の結果を表示する処理
    * @param onExpired 認証が切れていたときの処理
    */
  final case class Props(
      auth: AuthState,
      account: AccountView,
      suggestedUsername: String,
      onNotice: String => Callback,
      onExpired: Callback
  )

  /**
    * ユーザーIDを決めるフォームのProps
    *
    * @param suggested ユーザーIDの候補
    * @param onDone ユーザーIDを決めた後の処理
    * @param onExpired 認証が切れていたときの処理
    */
  private final case class UsernameProps(suggested: String, onDone: Callback, onExpired: Callback)

  /** ユーザーIDを決めるフォーム */
  private final val UsernameForm = ScalaFnComponent[UsernameProps] { props =>
    for {
      username <- useState(props.suggested)
      request <- AuthRequest.useAuthRequest(props.onExpired)
    } yield {
      val problem = AuthText.usernameProblem(username.value)
      <.form(
        VdomAttr("data-username-form") := "",
        ^.onSubmit ==>
          ((e: ReactEventFromHtml) =>
            e.preventDefaultCB >> Callback.when(problem.isEmpty)(request.send(AuthApi.chooseUsername(username.value))(_ => props.onDone))
          ),
        AccountUi.Field(AccountUi.FieldProps(
          "ユーザーID",
          "半角の英小文字・数字・_ の3〜16文字。後から変更できません。",
          "text",
          "username",
          username.value,
          problem,
          username.setState(_)
        )),
        errorView(request.error),
        <.button(
          ^.`type` := "submit",
          ^.className := AccountUi.PrimaryClass,
          ^.disabled := request.isBusy || problem.nonEmpty,
          ^.aria.busy := request.isBusy,
          if (request.isBusy) "保存中…" else "このIDにする"
        )
      )
    }
  }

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
        <.div(
          ^.className := "mb-3",
          <.b("メールアドレス"),
          if (hasEmail) " 登録済み" else " 未登録",
          if (!auth.canUseEmail) EmptyVdom
          else <.button(
            ^.`type` := "button",
            ^.className := s"$ButtonClass ml-3",
            ^.aria.expanded := editing.value,
            ^.onClick --> editing.modState(!_),
            if (editing.value) "やめる" else if (hasEmail) "変更する" else "追加する"
          ),
          if (editing.value)
            <.div(
              ^.className := "mt-2 border-l-2 border-[#d6dce3] pl-3",
              EmailForm.Component(EmailForm.Props(
                EmailForm.Purpose.Change,
                auth.turnstileSiteKey,
                isDisabled = false,
                editing.setState(false) >> props.onNotice("メールアドレスを登録しました。"),
                props.onExpired
              ))
            )
          else EmptyVdom
        ),
        <.b("外部アカウント"),
        errorView(identities.error),
        if (identities.value.isEmpty && identities.error.isEmpty) <.p("読み込み中…")
        else if (identities.value.exists(_.isEmpty)) <.p(^.className := NoteClass, "連携している外部アカウントはありません。")
        else EmptyVdom,
        <.ul(
          linked.toVdomArray { identity =>
            val name = auth.providerName(identity.provider)
            val label = if (identity.username.isEmpty) name else s"$name（${identity.username}）"
            <.li(
              ^.key := identity.id,
              VdomAttr("data-identity") := identity.id,
              ^.className := "flex flex-wrap items-center justify-between gap-2 border-b border-[#eee] py-2",
              <.span(label, <.span(^.className := s"block $NoteClass", s"${dateTime(identity.createdAt)} に連携")),
              ConfirmButton(ConfirmProps(
                "解除",
                "連携を解除しますか？",
                request.isBusy || isLast,
                request.send(AuthApi.unlinkIdentity(identity.id), onFailure = identities.reload)(_ =>
                  props.onNotice(s"$label の連携を解除しました。") >> identities.reload
                ),
                s"解除: $label"
              ))
            )
          }
        ),
        if (isLast && linked.nonEmpty)
          <.p(^.className := NoteClass, "最後のログイン方法なので解除できません。先に別のログイン方法を追加してください。")
        else EmptyVdom,
        errorView(request.error),
        if (auth.providers.isEmpty) EmptyVdom
        else OAuthButtons.Component(OAuthButtons.Props(auth.providers, "を追加", isLink = true, isDisabled = false, props.onExpired))
      )
    }
  }

  /** 公開投稿のアイコン */
  private final val Icon = ScalaFnComponent[Props] { props =>
    for {
      icon <- Remote.useRemote(() => AuthApi.readIcon(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
    } yield {
      val path = icon.value.flatten
      section("アイコン")(
        <.p(
          ^.className := s"mb-2 $NoteClass",
          "名前欄に !id を付けた公開投稿が、Misskey や Mastodon などに届いたときに表示されます。画像の中央を正方形に切り抜きます。"
        ),
        <.div(
          ^.className := "flex flex-wrap items-center gap-3",
          path.fold[VdomNode](EmptyVdom)(src => <.img(^.src := src, ^.alt := "今のアイコン", ^.width := "64px", ^.height := "64px")),
          <.label(
            (if (path.isEmpty) "画像を選ぶ" else "変更する") + " ",
            <.input(
              ^.`type` := "file",
              ^.accept := "image/*",
              ^.disabled := request.isBusy || icon.value.isEmpty,
              ^.onChange ==> { (event: ReactEventFromInput) =>
                val input = event.target
                val file = Option(input.files).flatMap(files => Option.when(files.length > 0)(files(0)))
                file.fold(Callback.empty)(chosen =>
                  request.send(AuthApi.changeIcon(chosen))(_ => props.onNotice("アイコンを変えました。") >> icon.reload)
                ) >> Callback { input.value = "" }
              }
            )
          ),
          if (path.isEmpty) EmptyVdom
          else ConfirmButton(ConfirmProps(
            "削除",
            "アイコンを削除しますか？",
            request.isBusy,
            request.send(AuthApi.removeIcon())(_ => props.onNotice("アイコンを削除しました。") >> icon.reload),
            "アイコンを削除"
          ))
        ),
        errorView(icon.error),
        errorView(request.error)
      )
    }
  }

  /** Client-ID認証だけのアカウントの正式登録 */
  private final val Upgrade = ScalaFnComponent[Props] { props =>
    val auth = props.auth
    val hasEmail = auth.canUseEmail && auth.turnstileSiteKey.nonEmpty
    if (!hasEmail && auth.providers.isEmpty) EmptyVdom
    else section("正式に登録する")(
      <.p(^.className := "mb-2", "ほかの端末からもログインでき、ブラウザを更新しても使えるようになります。Lvは引き継ぎます。元の認証方法には戻せません。"),
      if (auth.providers.isEmpty) EmptyVdom
      else OAuthButtons.Component(OAuthButtons.Props(auth.providers, "で登録する", isLink = true, isDisabled = false, props.onExpired)),
      if (hasEmail)
        <.details(
          ^.className := "mt-2 border border-[#d6dce3] px-3 py-2",
          <.summary(^.className := "cursor-pointer font-bold", "ID・メールアドレスで登録する"),
          <.div(
            ^.className := "mt-2",
            EmailForm.Component(EmailForm.Props(
              EmailForm.Purpose.Register,
              auth.turnstileSiteKey,
              isDisabled = false,
              props.onNotice("正式に登録しました。"),
              props.onExpired
            ))
          )
        )
      else EmptyVdom
    )
  }

  /** ログイン中のセッションとログアウト */
  private final val Sessions = ScalaFnComponent[Props] { props =>
    for {
      sessions <- Remote.useRemote(() => AuthApi.listSessions(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
    } yield section("ログイン中の端末")(
      errorView(sessions.error),
      sessions.value.fold[VdomNode](if (sessions.error.isEmpty) <.p("読み込み中…") else EmptyVdom) { list =>
        React.Fragment(
          <.p(^.className := NoteClass, s"${list.sessions.size} / ${list.limit}件。上限を超えると、古いものからログアウトします。"),
          <.ul(
            list.sessions.toVdomArray { session =>
              val name = UserAgentName.of(session.userAgent)
              <.li(
                ^.key := session.id,
                VdomAttr("data-session") := session.id,
                ^.className := "flex flex-wrap items-center justify-between gap-2 border-b border-[#eee] py-2",
                <.span(
                  ^.className := "min-w-0 wrap-anywhere",
                  ^.title := session.userAgent,
                  <.b(name),
                  s" ${if (session.isClient) "専ブラ" else "Web"}",
                  if (session.isCurrent) <.b(^.className := "ml-2 text-[#1a7f37]", "この端末") else EmptyVdom,
                  <.span(
                    ^.className := s"block $NoteClass",
                    s"${dateTime(session.createdAt)} にログイン・${dateTime(session.expiresAt)} まで有効",
                    session.lastPosted.fold("")(posted => s"・最終書き込み ${dateTime(posted)}")
                  )
                ),
                ConfirmButton(ConfirmProps(
                  "ログアウト",
                  if (session.isClient) "専ブラトークンも失効します。ログアウトしますか？" else "ログアウトしますか？",
                  request.isBusy,
                  request.send(AuthApi.revokeSession(session.id, session.isCurrent), onFailure = sessions.reload)(_ =>
                    props.onNotice(s"$name をログアウトしました。") >> Callback.unless(session.isCurrent)(sessions.reload)
                  ),
                  s"ログアウト: $name"
                ))
              )
            }
          )
        )
      },
      errorView(request.error),
      <.div(
        ^.className := "mt-3 flex flex-wrap gap-2",
        <.button(
          ^.`type` := "button",
          ^.className := ButtonClass,
          ^.disabled := request.isBusy,
          VdomAttr("data-logout") := "",
          ^.onClick --> request.send(AuthApi.logout(all = false))(_ => props.onNotice("ログアウトしました。")),
          "この端末からログアウト"
        ),
        ConfirmButton(ConfirmProps(
          "すべての端末からログアウト",
          "専ブラを含む全端末をログアウトし、専ブラトークンもすべて失効します。よろしいですか？",
          request.isBusy,
          request.send(AuthApi.logout(all = true))(_ => props.onNotice("すべての端末からログアウトしました。")),
          "すべての端末からログアウト"
        ))
      )
    )
  }

  /** アカウント管理の画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    val account = props.account
    <.div(
      section("アカウント")(
        <.dl(
          ^.className := "grid grid-cols-[7em_minmax(0,1fr)] gap-y-1 [&_dt]:text-[#697785]",
          <.dt("ユーザーID"),
          <.dd(account.username.fold[VdomNode]("未設定")(name => <.b(s"@$name"))),
          <.dt("認証方法"),
          <.dd(AuthText.method(account.method)),
          <.dt("登録"),
          <.dd(if (account.isRegistered) "正式登録済み" else "仮登録"),
          <.dt("Lv"),
          <.dd(s"Lv${account.lv}")
        ),
        if (account.isStaff) <.p(^.className := "mt-2", <.a(^.href := "/admin/", "管理画面を開く")) else EmptyVdom
      ),
      if (account.needsUsername)
        section("ユーザーIDを決める")(
          UsernameForm(UsernameProps(props.suggestedUsername, props.onNotice("ユーザーIDを決めました。"), props.onExpired))
        )
      else EmptyVdom,
      if (account.isRegistered) Icon(props) else EmptyVdom,
      if (account.isRegistered) LoginMethods(props) else Upgrade(props),
      Sessions(props)
    )
  }
}
