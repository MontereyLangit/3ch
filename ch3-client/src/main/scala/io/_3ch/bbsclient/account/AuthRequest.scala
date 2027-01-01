package io._3ch.bbsclient.account

import japgolly.scalajs.react.*

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 認証APIリクエスト
  *
  * @param isBusy 送信中フラグ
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
    * 認証APIに操作を送信します
    *
    * 送信中の場合は二重送信しない
    * 認証期限切れの場合は再認証の処理を呼ぶ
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
    * @param isBusy 送信中フラグ
    * @param error 直前の操作の失敗
    */
  private final case class State(isBusy: Boolean, error: Option[AuthError])

  /**
    * 認証APIリクエストの送信状態と送信処理を返します
    *
    * @param onExpired 認証が切れていたときの処理
    * @return 認証APIリクエストのHookResult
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
  * 再読込中は前の値を残す
  * 再読込失敗後も前の値を残す
  *
  * @param value 読み込んだ値
  * @param error 読み込みの失敗
  * @param reload 再読込処理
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
    * 再読込が重なった場合は最後に開始した処理の結果だけを使う
    *
    * @param load 読み込み
    * @param onExpired 認証が切れていたときの処理
    * @return 読込結果のHookResult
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
