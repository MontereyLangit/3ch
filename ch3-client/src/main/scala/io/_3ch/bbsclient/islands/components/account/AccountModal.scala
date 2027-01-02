package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.islands.components.layouts.RModal
import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import io._3ch.bbsclient.model.auth.OAuthReturn
import io._3ch.bbsclient.model.auth.AuthError
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * アカウント設定のモーダル
  *
  * 開いたときに認証状態を読み込み、ログインしていなければ認証・登録の画面を出す
  */
private[bbsclient] object AccountModal {

  /**
    * モーダルのタブ
    *
    * @param title タブの文言
    */
  enum View(val title: String) {
    case Profile extends View("プロフィール")
    case Security extends View("ログイン・セキュリティ")
    case ClientLink extends View("専ブラ連携")
  }

  /**
    * モーダルのProps
    *
    * @param view 最初に出す画面
    * @param tab ログインしていないときに出すタブ
    * @param result OAuthから戻ったときの結果
    * @param onClose 閉じる処理
    */
  final case class Props(view: View, tab: SignInPanel.Tab, result: Option[OAuthReturn], onClose: Callback)

  /**
    * 認証状態を取得します
    *
    * 認証状態の変更通知を受けるたびに再取得
    *
    * @return 認証状態のHookResult
    */
  def useAuthState: HookResult[Remote[AuthState]] = for {
    state <- Remote.useRemote(() => AuthApi.fetchSession(), Callback.empty)
    _ <- useEffectOnMount(CallbackTo {
      val listener: js.Function1[dom.Event, Unit] = _ => state.reload.runNow()
      dom.window.addEventListener(AuthApi.ChangedEvent, listener)
      Callback(dom.window.removeEventListener(AuthApi.ChangedEvent, listener))
    })
  } yield state

  /** 停止中のアカウントに出す画面 */
  private final val Restricted = ScalaFnComponent[Unit] { _ =>
    for {
      request <- AuthRequest.useAuthRequest(Callback.empty)
    } yield <.div(
      <.p(^.role := "alert", ^.className := "mb-3 font-bold", "焼かれています。。。"),
      AccountUIComponent.errorView(request.error),
      <.button(
        ^.`type` := "button",
        ^.className := AccountUIComponent.ButtonClass,
        ^.disabled := request.isBusy,
        ^.onClick --> request.send(AuthApi.logout(all = false))(_ => Callback.empty),
        "ログアウト"
      )
    )
  }

  /** アカウント設定のモーダル */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      auth <- useAuthState
      view <- useState(props.view)
      notice <- useState(props.result.fold("") {
        case OAuthReturn.Completed(_) => "外部アカウントで認証しました"
        case OAuthReturn.Failed(_)    => ""
      })
      problem <- useState(props.result.flatMap {
        case OAuthReturn.Failed(error) => Some(error)
        case OAuthReturn.Completed(_)  => None
      })
    } yield {
      val suggested = props.result.fold("") {
        case OAuthReturn.Completed(name) => name.getOrElse("")
        case OAuthReturn.Failed(_)       => ""
      }
      def announce(message: String): Callback = problem.setState(None) >> notice.setState(message)
      val onExpired = notice.setState("") >> problem.setState(Some(AuthError("sign_in_required"))) >> auth.reload
      val account = auth.value.flatMap(_.signedIn)

      val content: VdomNode = auth.value match {
        case None if auth.error.isEmpty => <.p(^.role := "status", "読み込み中…")
        case None                       => EmptyVdom
        case Some(state)                =>
          account match {
            case _ if !state.isEnabled   => <.p("現在、アカウント機能を利用できません。")
            case _ if state.isRestricted => Restricted()
            case Some(account)           =>
              view.value match {
                case View.Profile    => ProfilePanel.Component(ProfilePanel.Props(state, account, suggested, announce, onExpired))
                case View.Security   => SecurityPanel.Component(SecurityPanel.Props(state, account, announce, onExpired))
                case View.ClientLink => ClientLinkPanel.Component(ClientLinkPanel.Props(state.turnstileSiteKey, announce, onExpired))
              }
            case None =>
              React.Fragment(
                if (view.value == View.ClientLink && problem.value.isEmpty) <.p(^.className := "mb-3", "専ブラ連携には、先に認証かログインが必要です。")
                else EmptyVdom,
                // 認証が切れたときは、ログインから始められるようにする
                SignInPanel.Component.withKey(problem.value.exists(_.isSignInRequired).toString)(SignInPanel.Props(
                  state,
                  if (problem.value.exists(_.isSignInRequired)) SignInPanel.Tab.Login else props.tab,
                  announce("認証しました")
                ))
              )
          }
      }

      RModal.Component(RModal.Props(
        if (account.isEmpty) "認証・登録" else "アカウント設定",
        props.onClose,
        <.div(
          ^.className := "[&_button:not([role=tab])]:rounded-md [&_input]:rounded-md",
          account.fold[VdomNode](EmptyVdom)(_ =>
            <.nav(
              ^.className := "mb-3 flex gap-3 border-b border-[#d6dce3] text-[13px] sm:gap-5 sm:text-sm [&_button]:rounded-none",
              ^.aria.label := "アカウントのメニュー",
              View.values.toVdomArray { value =>
                val selected = view.value == value
                <.button(
                  ^.key := value.toString,
                  ^.`type` := "button",
                  VdomAttr("data-view") := value.toString,
                  (^.aria.current := "page").when(selected),
                  ^.className :=
                    (if (selected) "-mb-px cursor-pointer border-b-2 border-[#f66] pb-1.5 font-bold"
                     else "cursor-pointer pb-1.5 text-[#5f6b77] hover:text-[#333]"),
                  ^.onClick --> Callback.unless(selected)(announce("") >> view.setState(value)),
                  value.title
                )
              }
            )
          ),
          AccountUIComponent.statusView(notice.value),
          AccountUIComponent.errorView(problem.value),
          AccountUIComponent.errorView(auth.error),
          if (auth.error.isEmpty) EmptyVdom
          else <.button(^.`type` := "button", ^.className := AccountUIComponent.ButtonClass, ^.onClick --> auth.reload, "再読み込み"),
          content
        )
      ))
    }
  }
}
