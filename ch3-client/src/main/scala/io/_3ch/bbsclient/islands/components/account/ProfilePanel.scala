package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.storage.BrowserStorage
import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import io._3ch.bbsclient.islands.components.layouts.FormStyles
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

/**
  * プロフィールの画面
  */
private[bbsclient] object ProfilePanel {
  import AccountUIComponent.{ButtonClass, ConfirmButton, ConfirmProps, NoteClass, card, errorView, help, section}

  /**
    * 画面のProps
    *
    * @param auth 認証状態
    * @param account 現在のアカウント
    * @param suggestedUsername ユーザーIDの候補
    * @param onNotice 操作の結果を表示する処理
    * @param onExpired 認証切れ時の処理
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
    * @param onExpired 認証切れ時の処理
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
        AccountUIComponent.Field(AccountUIComponent.FieldProps(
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
          ^.className := AccountUIComponent.PrimaryClass,
          ^.disabled := request.isBusy || problem.nonEmpty,
          ^.aria.busy := request.isBusy,
          if (request.isBusy) "保存中…" else "このIDにする"
        )
      )
    }
  }

  /** Client-ID認証だけのアカウントの正式登録 */
  private final val Upgrade = ScalaFnComponent[Props] { props =>
    val auth = props.auth
    val hasEmail = auth.canUseEmail && auth.turnstileSiteKey.nonEmpty
    if (!hasEmail && auth.providers.isEmpty) EmptyVdom
    else section("本登録")(
      <.div(
        ^.className := "p-3",
        <.p("ほかの端末からもログインできるようになります。忍法帖のLvは引き継ぎ、元の認証方法には戻せません。"),
        if (auth.providers.isEmpty) EmptyVdom
        else <.div(
          <.b(AuthText.method("oauth")),
          OAuthButtons.Component(OAuthButtons.Props(auth.providers, "で登録", isLink = true, isDisabled = false, props.onExpired))
        ),
        if (hasEmail)
          <.details(
            ^.className := "mt-2 rounded-md border border-[#d6dce3] px-3 py-2",
            <.summary(^.className := "cursor-pointer font-bold", AuthText.method("email")),
            <.div(
              ^.className := "mt-2",
              EmailForm.Component(EmailForm.Props(
                EmailForm.Purpose.Register,
                auth.turnstileSiteKey,
                isDisabled = false,
                props.onNotice("本登録しました"),
                props.onExpired
              ))
            )
          )
        else EmptyVdom
      )
    )
  }

  /**
    * アイコンの表示を返します
    *
    * 画像が無いときは、ユーザーIDの頭文字を出す
    *
    * @param path 画像のパス
    * @param username ユーザーID
    * @return 64pxのアイコン
    */
  private def iconView(path: Option[String], username: Option[String]): VdomElement =
    path.fold[VdomElement](
      <.span(
        ^.className := "flex size-16 flex-none items-center justify-center rounded-md bg-[#e6ebf0] text-2xl font-bold text-[#697785]",
        ^.aria.hidden := true,
        username.fold("?")(_.take(1).toUpperCase)
      )
    )(src => <.img(^.className := "size-16 flex-none rounded-md object-cover", ^.src := src, ^.alt := "今のアイコン"))

  /**
    * ユーザーID・忍法帖・登録状態の表示を返します
    *
    * @param account アカウント
    * @return プロフィールの概要
    */
  private def summary(account: AccountView): VdomElement =
    <.div(
      ^.className := "min-w-0 flex-1",
      <.p(^.className := "text-base font-bold wrap-anywhere", account.username.fold("ユーザーID未設定")(name => s"@$name")),
      <.p(
        ^.className := "mt-1 flex flex-wrap items-center gap-2",
        <.span(s"忍法帖 Lv.${account.lv}"),
        <.span(
          ^.className := s"${AccountUIComponent.BadgeClass} " +
            (if (account.isRegistered) AccountUIComponent.GoodColor else AccountUIComponent.CautionColor),
          if (account.isRegistered) "本登録済" else AuthText.method("client_id")
        ),
        if (account.isStaff) <.a(^.href := "/admin/", "管理画面") else EmptyVdom
      )
    )

  /** 登録済みのアカウントのアイコンと概要 */
  private final val Icon = ScalaFnComponent[Props] { props =>
    for {
      icon <- Remote.useRemote(() => AuthApi.fetchIcon(), props.onExpired)
      request <- AuthRequest.useAuthRequest(props.onExpired)
      picker <- useRefToVdom[dom.html.Input]
    } yield {
      val path = icon.value.flatten
      <.div(
        ^.className := "p-3",
        <.div(^.className := "flex items-center gap-3", iconView(path, props.account.username), summary(props.account)),
        <.div(
          ^.className := "mt-3 flex flex-wrap items-center gap-2",
          <.input(
            ^.`type` := "file",
            ^.className := "hidden",
            ^.accept := "image/*",
            ^.aria.label := "アイコンの画像",
            ^.onChange ==> { (event: ReactEventFromInput) =>
              val input = event.target
              val file = Option(input.files).flatMap(files => Option.when(files.length > 0)(files(0)))
              file.fold(Callback.empty)(chosen =>
                request.send(AuthApi.changeIcon(chosen))(_ => props.onNotice("アイコンを変更しました") >> icon.reload)
              ) >> Callback { input.value = "" }
            }
          ).withRef(picker),
          <.button(
            ^.`type` := "button",
            ^.className := ButtonClass,
            ^.disabled := request.isBusy || icon.value.isEmpty,
            ^.aria.busy := request.isBusy,
            ^.onClick --> picker.foreach(_.click()),
            if (request.isBusy) "処理中…" else "画像を変更"
          ),
          if (path.isEmpty) EmptyVdom
          else ConfirmButton(ConfirmProps(
            "削除",
            "アイコンを削除しますか？",
            request.isBusy,
            request.send(AuthApi.removeIcon())(_ => props.onNotice("アイコンを削除しました") >> icon.reload),
            "アイコンを削除"
          ))
        ),
        <.p(^.className := s"mt-2 $NoteClass", "公開書き込み（!id）時に使用されます"),
        errorView(icon.error),
        errorView(request.error)
      )
    }
  }

  /** このブラウザだけで使うフィードの閲覧設定 */
  private final val FeedSettings = ScalaFnComponent[Unit] { _ =>
    for {
      direct <- useState(BrowserStorage.openThreadsDirectly)
      unread <- useState(BrowserStorage.showsUnread)
      seconds <- useState(BrowserStorage.feedSeconds.toString)
    } yield {
      def interval(raw: String): Option[Int] = raw.toIntOption.filter(n => n >= 1 && n <= 3600)
      val invalid = interval(seconds.value).isEmpty
      section("スレッドフィード")(
        <.label(
          ^.className := "block px-3 py-2",
          <.input(
            ^.`type` := "checkbox",
            ^.checked := direct.value,
            ^.onChange ==> { (e: ReactEventFromInput) =>
              val checked = e.target.checked
              direct.setState(checked) >> Callback(BrowserStorage.setOpenThreadsDirectly(checked))
            }
          ),
          " スレッドを直接開く"
        ),
        <.label(
          ^.className := "block px-3 py-2",
          <.input(
            ^.`type` := "checkbox",
            ^.checked := unread.value,
            ^.onChange ==> { (e: ReactEventFromInput) =>
              val checked = e.target.checked
              unread.setState(checked) >> Callback(BrowserStorage.setShowsUnread(checked))
            }
          ),
          " 未読分をすべて表示"
        ),
        <.div(
          ^.className := "px-3 py-2",
          <.label(^.htmlFor := "feed-seconds", "自動更新間隔（秒）"),
          <.input(
            ^.id := "feed-seconds",
            ^.`type` := "number",
            ^.className := s"ml-2 w-20 ${FormStyles.FieldClass}",
            VdomAttr("min") := "1",
            VdomAttr("max") := "3600",
            VdomAttr("aria-invalid") := invalid.toString,
            ^.value := seconds.value,
            ^.onChange ==> { (e: ReactEventFromInput) =>
              val raw = e.target.value
              seconds.setState(raw) >> Callback(interval(raw).foreach(BrowserStorage.setFeedSeconds))
            }
          ),
          if invalid then <.p(^.role := "alert", "1〜3600の整数を入力してください。") else EmptyVdom,
          <.p(^.className := NoteClass, "このブラウザにのみ保存されます。")
        )
      )
    }
  }

  /** プロフィールの画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    val account = props.account
    <.div(
      card(
        if (account.isRegistered) Icon(props)
        else <.div(^.className := "flex items-center gap-3 p-3", iconView(None, account.username), summary(account))
      ),
      if (account.needsUsername)
        section("ユーザーIDを決める")(<.div(
          ^.className := "p-3",
          UsernameForm(UsernameProps(props.suggestedUsername, props.onNotice("ユーザーIDを決めました"), props.onExpired))
        ))
      else EmptyVdom,
      if (account.isRegistered) EmptyVdom else Upgrade(props),
      FeedSettings(),
      help(
        if (account.isRegistered)
          <.li("名前欄に !id を入れると公開書き込みになり、IDの代わりにユーザーIDが出ます。アイコンは、Misskey や Mastodon などに届いたときに表示されます。")
        else <.li("「認証のみ」の場合は、この端末のこのブラウザだけで使えます。"),
        if (account.isRegistered) <.li("アイコンの画像は、中央を正方形に切り抜きます。") else EmptyVdom,
        <.li("忍法帖のLvが上がると、投稿の規制がゆるくなります。")
      )
    )
  }
}
