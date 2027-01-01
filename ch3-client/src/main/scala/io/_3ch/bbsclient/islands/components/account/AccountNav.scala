package io._3ch.bbsclient.islands.components.account

import io._3ch.bbsclient.islands.components.layouts.LinkStyles
import io._3ch.bbsclient.model.auth.OAuthReturn
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * ヘッダーのアカウントメニュー
  *
  * サーバーの描画とhydrationでは何も出さず、マウント後に認証状態を読み込んで表示する
  * 認証を使えない環境では何も出さない
  */
private[bbsclient] object AccountNav {

  /**
    * 開いているモーダル
    *
    * @param view 最初に出す画面
    * @param tab ログインしていないときに出すタブ
    * @param result OAuthから戻ったときの結果
    */
  private final case class Opened(view: AccountModal.View, tab: SignInPanel.Tab, result: Option[OAuthReturn])

  /**
    * URLからOAuthの認証結果を読み取って削除します
    *
    * @return OAuthの認証結果
    */
  private def readAndClearOAuthReturn(): Option[OAuthReturn] = {
    val location = dom.window.location
    val result = OAuthReturn.parse(location.hash, value => Try(js.URIUtils.decodeURIComponent(value)).toOption)
    if (result.nonEmpty) dom.window.history.replaceState(dom.window.history.state, "", location.pathname + location.search)
    result
  }

  /** ヘッダーのアカウントメニュー */
  final val Component = ScalaFnComponent[Unit] { _ =>
    for {
      auth <- AccountModal.useAuthState
      opened <- useState(Option.empty[Opened])
      _ <- useEffectOnMount(Callback {
        readAndClearOAuthReturn().foreach { result =>
          opened.setState(Some(Opened(AccountModal.View.Profile, SignInPanel.Tab.Register, Some(result)))).runNow()
        }
      })
    } yield {
      def button(label: String, view: AccountModal.View, tab: SignInPanel.Tab) =
        <.button(
          ^.`type` := "button",
          ^.className := LinkStyles.MenuItemClass,
          ^.aria.haspopup := "dialog",
          ^.onClick --> opened.setState(Some(Opened(view, tab, None))),
          label
        )

      val menu: VdomNode = auth.value.filter(_.isEnabled).fold[VdomNode](EmptyVdom) { state =>
        val signedOut = !state.account.exists(_.isAuthenticated)
        <.nav(
          ^.className := "border-t border-[#bdbdbd] pb-2",
          ^.aria.label := "アカウント",
          <.div(
            ^.className := "px-2.5 pt-2.5",
            "■ アカウント：",
            state.account.filter(_.isAuthenticated).flatMap(_.username).fold[VdomNode](EmptyVdom)(name =>
              <.div(^.className := "pl-2 text-[#333]", s"@$name")
            )
          ),
          if (signedOut)
            React.Fragment(
              button("認証・登録", AccountModal.View.Profile, SignInPanel.Tab.Register),
              button("ログイン", AccountModal.View.Profile, SignInPanel.Tab.Login)
            )
          else
            React.Fragment(
              button("アカウント設定", AccountModal.View.Profile, SignInPanel.Tab.Login),
              button("専ブラ連携管理", AccountModal.View.ClientLink, SignInPanel.Tab.Login)
            ),
          <.a(^.className := LinkStyles.MenuItemClass, ^.href := "/admin/", "管理者ログイン")
        )
      }
      React.Fragment(
        menu,
        opened.value.fold[VdomNode](EmptyVdom)(open =>
          // 狭い画面で左メニューが閉じていても見えるように、メニューの外に描画する
          ReactPortal(
            AccountModal.Component(AccountModal.Props(open.view, open.tab, open.result, opened.setState(None))),
            dom.document.body
          )
        )
      )
    }
  }
}
