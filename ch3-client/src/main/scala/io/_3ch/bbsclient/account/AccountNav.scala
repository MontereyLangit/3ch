package io._3ch.bbsclient.account

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * ヘッダーのアカウントメニュー
  *
  * サーバーの描画とhydrationでは何も出さず、マウント後に認証の状態を読み込んで表示する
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
  private final case class Opened(view: AccountDialog.View, tab: SignInPanel.Tab, result: Option[OAuthReturn])

  /**
    * OAuthから戻ったときの結果を読み、URLから消します
    *
    * @return OAuthから戻ったときの結果
    */
  private def takeOAuthReturn(): Option[OAuthReturn] = {
    val location = dom.window.location
    val result = OAuthReturn.parse(location.hash, value => Try(js.URIUtils.decodeURIComponent(value)).toOption)
    if (result.nonEmpty) dom.window.history.replaceState(dom.window.history.state, "", location.pathname + location.search)
    result
  }

  /** ヘッダーのアカウントメニュー */
  final val Component = ScalaFnComponent[Unit] { _ =>
    for {
      auth <- AccountDialog.useAuthState
      opened <- useState(Option.empty[Opened])
      _ <- useEffectOnMount(Callback {
        takeOAuthReturn().foreach { result =>
          opened.setState(Some(Opened(AccountDialog.View.Account, SignInPanel.Tab.Register, Some(result)))).runNow()
        }
      })
    } yield {
      def button(label: VdomNode, view: AccountDialog.View, tab: SignInPanel.Tab) =
        <.button(
          ^.`type` := "button",
          ^.className := "cursor-pointer text-[#333] hover:text-[#2464b5]",
          ^.aria.haspopup := "dialog",
          ^.onClick --> opened.setState(Some(Opened(view, tab, None))),
          label
        )

      val menu: VdomNode = auth.value.filter(_.isEnabled).fold[VdomNode](EmptyVdom) { state =>
        val signedOut = state.account.filter(_.isAuthenticated).isEmpty
        <.nav(
          ^.className := "left-menu-account",
          ^.aria.label := "アカウント",
          "■ アカウント",
          if (signedOut)
            React.Fragment(
              button("認証・登録", AccountDialog.View.Account, SignInPanel.Tab.Register),
              <.span("|"),
              button("ログイン", AccountDialog.View.Account, SignInPanel.Tab.Login)
            )
          else
            React.Fragment(
              button(
                React.Fragment(
                  <.b(state.account.flatMap(_.username).fold("アカウント")(name => s"@$name")),
                  <.span(^.className := "ml-1.5 border border-[#d6dce3] bg-white px-1 text-xs", s"Lv${state.account.fold(0)(_.lv)}")
                ),
                AccountDialog.View.Account,
                SignInPanel.Tab.Login
              ),
              <.span("|"),
              button("専ブラ連携", AccountDialog.View.ClientLink, SignInPanel.Tab.Login)
            ),
          <.a(^.href := "/admin/", "管理者ログイン")
        )
      }
      React.Fragment(
        menu,
        opened.value.fold[VdomNode](EmptyVdom)(open =>
          AccountDialog.Component(AccountDialog.Props(open.view, open.tab, open.result, opened.setState(None)))
        )
      )
    }
  }
}
