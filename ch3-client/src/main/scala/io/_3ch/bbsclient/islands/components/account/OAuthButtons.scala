package io._3ch.bbsclient.islands.components.account

import io._3ch.ch3.common.model.auth.*
import io._3ch.bbsclient.api.AuthApi
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js

/**
  * 外部アカウントを選ぶボタン
  *
  * 端末情報は採取しない
  */
private[bbsclient] object OAuthButtons {

  /**
    * ボタンのProps
    *
    * @param providers 選べるプロバイダ
    * @param suffix プロバイダ名の後に付ける文言
    * @param isLink 現在のアカウントへの連携フラグ
    * @param isDisabled 連携ボタンの無効化フラグ
    * @param onExpired 認証切れ時の処理
    */
  final case class Props(providers: List[OAuthProviderView], suffix: String, isLink: Boolean, isDisabled: Boolean, onExpired: Callback)

  /** 外部アカウントを選ぶボタン */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      request <- AuthRequest.useAuthRequest(props.onExpired)
      leaving <- useState(false)
      _ <- useEffectOnMount(CallbackTo {
        // プロバイダの画面から「戻る」で戻ったときに、押せない状態のまま残さない
        val onPageShow: js.Function1[dom.PageTransitionEvent, Unit] = event => if (event.persisted) leaving.setState(false).runNow()
        dom.window.addEventListener("pageshow", onPageShow)
        Callback(dom.window.removeEventListener("pageshow", onPageShow))
      })
    } yield {
      val busy = request.isBusy || leaving.value
      def start(provider: OAuthProviderView): Callback = {
        val location = dom.window.location
        request.send(AuthApi.startOAuth(provider.key, location.pathname + location.search, props.isLink)) { url =>
          leaving.setState(true) >> Callback(dom.window.location.assign(url))
        }
      }
      <.div(
        ^.className := "my-2",
        <.div(
          ^.className := "flex flex-wrap gap-2",
          props.providers.toVdomArray(provider =>
            <.button(
              ^.key := provider.key,
              ^.`type` := "button",
              ^.className := AccountUIComponent.ButtonClass,
              ^.disabled := busy || props.isDisabled,
              ^.aria.busy := busy,
              VdomAttr("data-oauth") := provider.key,
              ^.onClick --> start(provider),
              s"${provider.name}${props.suffix}"
            )
          )
        ),
        if (busy) <.p(^.role := "status", ^.className := AccountUIComponent.NoteClass, "移動しています…") else EmptyVdom,
        AccountUIComponent.errorView(request.error)
      )
    }
  }
}
