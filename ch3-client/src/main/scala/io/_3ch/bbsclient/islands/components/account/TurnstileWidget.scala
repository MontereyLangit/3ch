package io._3ch.bbsclient.islands.components.account

import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * Turnstileの確認欄
  *
  * トークンは一度しか使えない
  * 送信した後は、keyを変えて作り直すこと
  */
private[bbsclient] object TurnstileWidget {

  /** TurnstileのスクリプトのURL */
  private val ScriptUrl = "https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit"

  /**
    * 確認欄のProps
    *
    * 期限切れと失敗では、onToken に空文字列を渡す
    *
    * @param siteKey サイトキー
    * @param onToken トークンを受け取る処理
    */
  final case class Props(siteKey: String, onToken: String => Callback)

  private def api: Option[js.Dynamic] = {
    val turnstile = dom.window.asInstanceOf[js.Dynamic].selectDynamic("turnstile")
    Option.when(!js.isUndefined(turnstile) && turnstile != null)(turnstile)
  }

  /**
    * スクリプトを読み込みます
    *
    * 読み込み済みか読み込み中なら、二重に足さない
    *
    * @param onReady 読込成功時の処理
    * @param onError 読込失敗時の処理
    * @return 登録したイベントリスナーを外す処理
    */
  private def load(onReady: () => Unit, onError: () => Unit): () => Unit = {
    val existing = Option(dom.document.querySelector(s"script[src='$ScriptUrl']"))
    val script = existing.getOrElse {
      val created = dom.document.createElement("script").asInstanceOf[dom.html.Script]
      created.src = ScriptUrl
      created.async = true
      dom.document.head.appendChild(created)
      created
    }
    val ready: js.Function1[dom.Event, Unit] = _ => onReady()
    val failed: js.Function1[dom.Event, Unit] = _ => {
      // 残すと、次に開いたときに読み込み直せない
      script.remove()
      onError()
    }
    script.addEventListener("load", ready)
    script.addEventListener("error", failed)
    () => {
      script.removeEventListener("load", ready)
      script.removeEventListener("error", failed)
    }
  }

  /** Turnstileの確認欄 */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      container <- useRefToVdom[dom.html.Element]
      failed <- useState(false)
      _ <- useEffectOnMount(CallbackTo {
        var widget = Option.empty[js.Any]
        def render(): Unit = for {
          element <- container.get.runNow()
          turnstile <- api
          if widget.isEmpty
        } {
          val received: js.Function1[String, Unit] = token => props.onToken(token).runNow()
          val expired: js.Function0[Unit] = () => props.onToken("").runNow()
          val error: js.Function0[Boolean] = () => {
            (props.onToken("") >> failed.setState(true)).runNow()
            true
          }
          widget = Some(turnstile.render(
            element,
            js.Dictionary[js.Any](
              "sitekey" -> props.siteKey,
              "callback" -> received,
              "expired-callback" -> expired,
              "timeout-callback" -> expired,
              "error-callback" -> error
            )
          ))
        }
        val detach = if (api.isDefined) {
          render()
          () => ()
        } else load(() => render(), () => failed.setState(true).runNow())
        Callback {
          detach()
          widget.foreach(id => Try(api.foreach(_.remove(id))))
        }
      })
    } yield <.div(
      ^.className := "my-3",
      VdomAttr("data-turnstile") := "",
      <.div().withRef(container),
      if (failed.value) <.p(^.role := "alert", ^.className := "text-[#f00]", "確認欄を読み込めませんでした。ページを再読み込みしてください。")
      else EmptyVdom
    )
  }
}
