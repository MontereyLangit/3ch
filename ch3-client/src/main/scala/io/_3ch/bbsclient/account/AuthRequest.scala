package io._3ch.bbsclient.account

import japgolly.scalajs.react.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 認証のAPIへの操作の送信
  *
  * @param isBusy 送信中か
  * @param error 直前の操作の失敗
  * @param fail 失敗を表示する処理
  * @param running 送信中かを同期で調べるためのref
  * @param mounted コンポーネントがマウント中かを持つref
  * @param setState 送信の状態を更新する処理
  * @param onExpired 認証が切れていたときの処理
  */
private[bbsclient] final class AuthRequest private (
    val isBusy: Boolean,
    val error: Option[AuthError],
    val fail: Option[AuthError] => Callback,
    running: Hooks.UseRef[Boolean],
    mounted: Hooks.UseRef[Boolean],
    setState: AuthRequest.State => Callback,
    onExpired: Callback
) {

  /**
    * 操作を送ります
    *
    * 送信中なら何もしないので、二重に送られることはない
    * 認証が切れていたら、再認証の処理を呼ぶ
    *
    * @param call 操作
    * @param onSuccess 成功したときの処理
    * @param onFailure 失敗したときの処理
    * @return 送信の処理
    */
  def send[A](call: => AuthApi.Reply[A], onFailure: Callback = Callback.empty)(onSuccess: A => Callback): Callback =
    Callback.unless(running.value)(Callback {
      running.value = true
      setState(AuthRequest.State(isBusy = true, None)).runNow()
      Future.delegate(call).recover { case NonFatal(_) => Left(AuthError.Network) }.foreach { reply =>
        running.value = false
        if (mounted.value) {
          setState(AuthRequest.State(isBusy = false, reply.left.toOption)).runNow()
          reply.fold(error => onFailure >> Callback.when(error.isSignInRequired)(onExpired), onSuccess).runNow()
        }
      }
    })
}

/**
  * [[AuthRequest]]を作るHooks
  */
private[bbsclient] object AuthRequest {

  /**
    * 送信の状態
    *
    * @param isBusy 送信中か
    * @param error 直前の操作の失敗
    */
  private final case class State(isBusy: Boolean, error: Option[AuthError])

  /**
    * 操作の送信を扱う[[AuthRequest]]を作ります
    *
    * @param onExpired 認証が切れていたときの処理
    * @return HookResult[AuthRequest]
    */
  def useAuthRequest(onExpired: Callback): HookResult[AuthRequest] = for {
    state <- useState(State(isBusy = false, None))
    running <- useRef(false)
    mounted <- useRef(false)
    _ <- useEffectOnMount(CallbackTo {
      mounted.value = true
      Callback { mounted.value = false }
    })
  } yield new AuthRequest(
    state.value.isBusy,
    state.value.error,
    error => state.modState(_.copy(error = error)),
    running,
    mounted,
    state.setState(_),
    onExpired
  )
}

/**
  * APIから読み込んだ値
  *
  * 一度も読み込めていなければ、value は None
  * 読み込み直している間と、読み込み直しに失敗した後は、前の値を残す
  *
  * @param value 読み込んだ値
  * @param error 読み込みの失敗
  * @param reload 読み込み直す処理
  */
private[bbsclient] final case class Remote[A](value: Option[A], error: Option[AuthError], reload: Callback)

/**
  * [[Remote]]を作るHooks
  */
private[bbsclient] object Remote {

  /**
    * 読み込みの状態
    *
    * @param value 読み込んだ値
    * @param error 読み込みの失敗
    */
  private final case class State[A](value: Option[A], error: Option[AuthError])

  /**
    * マウント時に値を読み込みます
    *
    * 読み込み直しが重なったら、最後に始めた読み込みの結果だけを使う
    *
    * @param load 読み込み
    * @param onExpired 認証が切れていたときの処理
    * @return HookResult[Remote]
    */
  def useRemote[A](load: () => AuthApi.Reply[A], onExpired: Callback): HookResult[Remote[A]] = for {
    state <- useState(State[A](None, None))
    latest <- useRef(0)
    reload = Callback {
      latest.value += 1
      val current = latest.value
      load().foreach { reply =>
        if (latest.value == current)
          reply.fold(
            error => state.modState(_.copy(error = Some(error))) >> Callback.when(error.isSignInRequired)(onExpired),
            value => state.setState(State(Some(value), None))
          ).runNow()
      }
    }
    _ <- useEffectOnMount(CallbackTo {
      reload.runNow()
      Callback { latest.value += 1 }
    })
  } yield Remote(state.value.value, state.value.error, reload)
}
