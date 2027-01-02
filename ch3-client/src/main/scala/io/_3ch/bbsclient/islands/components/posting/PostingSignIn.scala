package io._3ch.bbsclient.islands.components.posting

import io._3ch.bbsclient.islands.components.account.{AccountModal, AccountUIComponent, SignInPanel}
import io._3ch.bbsclient.api.AuthApi
import io._3ch.ch3.common.model.auth.AuthState
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 書き込みを拒否されたときに出す認証の案内
  *
  * 認証が要らなければ、button は何も出さない
  *
  * @param button 書き込みフォームの中に出す案内とボタン
  * @param dialog 書き込みフォームの外に置くモーダル
  */
private[islands] final case class PostingSignIn(button: VdomNode, dialog: VdomNode)

/**
  * [[PostingSignIn]]を作るHooks
  */
private[islands] object PostingSignIn {

  private given Reusability[SubmitResult] = Reusability.byRef

  /**
    * 書き込みを拒否されたときに、認証済みでなければ認証の案内を出します
    *
    * 入力した内容は書き込みフォームに残るので、認証した後にもう一度送信できる
    *
    * @param result 直近の送信結果
    * @return 認証案内のHookResult
    */
  def usePostingSignIn(result: SubmitResult): HookResult[PostingSignIn] = for {
    needed <- useState(false)
    opened <- useState(false)
    _ <- useEffectWithDeps(result) {
      case SubmitResult.Error(_) =>
        CallbackTo {
          var active = true
          def check(): Unit = AuthApi.fetchSession().foreach { reply =>
            if (active) needed.setState(reply.exists(isSignInNeeded)).runNow()
          }
          val listener: js.Function1[dom.Event, Unit] = _ => check()
          dom.window.addEventListener(AuthApi.ChangedEvent, listener)
          check()
          Callback {
            active = false
            dom.window.removeEventListener(AuthApi.ChangedEvent, listener)
          }
        }
      case _ => needed.setState(false).map(_ => Callback.empty)
    }
  } yield PostingSignIn(
    if (needed.value)
      <.p(
        ^.className := "my-1 text-sm",
        VdomAttr("data-post-sign-in") := "",
        "書き込みには認証・登録が必要な場合があります。入力した内容はそのまま残ります。",
        <.button(
          ^.`type` := "button",
          ^.className := s"ml-2 ${AccountUIComponent.ButtonClass}",
          ^.onClick --> opened.setState(true),
          "認証・登録"
        )
      )
    else EmptyVdom,
    if (opened.value)
      AccountModal.Component(AccountModal.Props(
        AccountModal.View.Profile,
        SignInPanel.Tab.Register,
        None,
        opened.setState(false)
      ))
    else EmptyVdom
  )

  private def isSignInNeeded(state: AuthState): Boolean = state.isEnabled && !state.isRestricted && state.signedIn.isEmpty
}
