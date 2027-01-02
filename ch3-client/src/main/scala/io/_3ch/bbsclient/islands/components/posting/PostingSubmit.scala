package io._3ch.bbsclient.islands.components.posting

import io._3ch.ch3.common.model.{PostingOutcome, PostingPage, PostingResponse}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.callback.AsyncCallback
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.concurrent.duration.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/**
  * 書き込み結果の表示内容
  */
private[islands] sealed trait SubmitResult

/**
  * 書き込み結果の種類
  */
private[islands] object SubmitResult {

  /**
    * 結果の表示なし
    */
  case object Idle extends SubmitResult

  /**
    * 書き込み拒否
    *
    * @param message 拒否理由
    */
  final case class Error(message: String) extends SubmitResult

  /**
    * 書き込み確認
    *
    * @param summary 確認内容
    * @param terms 利用規約
    */
  final case class Cookie(summary: String, terms: String) extends SubmitResult

  /**
    * 応答の解析またはページ移動の失敗
    *
    * @param message 案内文
    */
  final case class Unknown(message: String) extends SubmitResult
}

/**
  * 送信ボタンの表示状態
  *
  * 送信中かどうかはuseFormStatusで判定する
  */
private[islands] enum SubmitPhase {

  /**
    * 通常
    */
  case Ready

  /**
    * 書き込み成功後のページ移動中
    */
  case Leaving
}

/**
  * 送信ボタンの表示状態の比較
  */
private[islands] object SubmitPhase {
  given Reusability[SubmitPhase] = Reusability.by_==
}

/**
  * 書き込みフォームの送信処理と表示状態
  *
  * @param action フォームに設定するactionとマウント前のmethod
  * @param result 直近の送信結果
  * @param phase 送信ボタンの表示状態
  */
private[islands] final case class PostingSubmit(action: TagMod, result: SubmitResult, phase: SubmitPhase)

/**
  * 書き込みフォームの送信と応答処理
  */
private[islands] object PostingSubmit {

  /** 応答を判別できない場合の案内文 */
  private val UnknownMessage = "書き込みに失敗しました"

  /** ページ移動失敗時の案内文 */
  private val NoRedirectMessage = "書き込みは完了しましたが、移動先を取得できませんでした。スレ一覧を再読み込みしてください。"

  /** 画像アップロード中の案内文 */
  private val UploadingMessage = "アップロード中です。完了してから送信してください"

  /** 移動を始めてから、移動しなかったとみなして通常に戻すまでの時間 */
  private val LeaveTimeout: FiniteDuration = 10.seconds

  /**
    * br要素を改行に変換した本文を返します
    */
  private def textWithBreaks(node: dom.Node): String = {
    if node.nodeType == dom.Node.TEXT_NODE then node.textContent
    else if node.nodeName.equalsIgnoreCase("br") then "\n"
    else (0 until node.childNodes.length).map(i => textWithBreaks(node.childNodes(i))).mkString
  }

  private def parsePage(html: String): PostingPage = {
    val doc = new dom.DOMParser().parseFromString(html, dom.MIMEType.`text/html`)
    def text(selector: String): Option[String] = Option(doc.querySelector(selector)).map(textWithBreaks)
    PostingPage(
      title = Option(doc.querySelector("title")).fold("")(_.textContent),
      errorText = text("font > b"),
      refreshContent = Option(doc.querySelector("meta[http-equiv=\"refresh\"]")).flatMap(m => Option(m.getAttribute("content"))),
      cookieSummary = text("ul").getOrElse(""),
      cookieTerms = text("body > b").getOrElse("")
    )
  }

  /**
    * bbs.cgiにUTF-8のフォームデータを送信します
    *
    * 通信失敗時はUnrecognized
    */
  private def postForm(payload: String): Future[PostingOutcome] = {
    Future.delegate {
      val params = new dom.URLSearchParams(payload)
      val init = new dom.RequestInit {}
      init.method = dom.HttpMethod.POST
      init.credentials = dom.RequestCredentials.`same-origin`
      init.body = params
      dom.fetch("/test/bbs.cgi", init).toFuture.flatMap { r =>
        val charset = PostingResponse.charset(Option(r.headers.get("content-type")).getOrElse(""))
        r.arrayBuffer().toFuture.map { buffer =>
          val decoder = js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)(charset)
          val outcome = PostingResponse.classify(parsePage(decoder.decode(buffer).asInstanceOf[String]))
          val posted = Option(r.headers.get("x-resnum")).exists(_.matches("[0-9]+"))
          if posted then
            outcome match {
              case success: PostingOutcome.Posted => success
              case _                              => PostingOutcome.Posted(None)
            }
          else outcome
        }
      }
    }.recover { case _ => PostingOutcome.Unrecognized }
  }

  /**
    * 送信ボタンを移動中に切り替えてページを移動します
    *
    * 移動時に例外が発生したら通常表示に戻す
    */
  private def leave(setPhase: SubmitPhase => Callback)(navigate: => Unit): SubmitResult = {
    setPhase(SubmitPhase.Leaving).runNow()
    Try(navigate).fold(
      _ => {
        setPhase(SubmitPhase.Ready).runNow()
        SubmitResult.Unknown(NoRedirectMessage)
      },
      _ => SubmitResult.Idle
    )
  }

  /**
    * 書き込みフォームを送信します
    *
    * 成功時は下書きを消し、フィードを更新するかページを移動する
    * 失敗時は入力を残す
    */
  private def submitAction(props: PostingForm.Props, fields: PostingFields, upload: ImgurUpload, setPhase: SubmitPhase => Callback)(
      previous: SubmitResult,
      formData: dom.FormData
  ): AsyncCallback[SubmitResult] = {
    if upload.isUploading() then {
      AsyncCallback.delay {
        upload.setStatus(UploadingMessage).runNow()
        previous
      }
    } else {
      val params = js.Dynamic.newInstance(js.Dynamic.global.URLSearchParams)(formData)
      params.set("submit", "書き込む")
      val payload = params.toString()
      AsyncCallback.fromFuture(postForm(payload)).map {
        case PostingOutcome.Posted(redirect) =>
          fields.clearPosted.runNow()
          if props.onPosted.isDefined then {
            props.onPosted.foreach(_.runNow())
            SubmitResult.Idle
          } else if props.threadKey.isDefined then leave(setPhase)(dom.window.location.reload())
          else {
            redirect match {
              case Some(url) => leave(setPhase)(dom.window.location.assign(url))
              case None      => SubmitResult.Unknown(NoRedirectMessage)
            }
          }
        case PostingOutcome.Rejected(message)           => SubmitResult.Error(message)
        case PostingOutcome.NeedsCookie(summary, terms) => SubmitResult.Cookie(summary, terms)
        case PostingOutcome.Unrecognized                => SubmitResult.Unknown(UnknownMessage)
      }
    }
  }

  /**
    * 書き込みの送信と結果表示を管理します
    *
    * ページ移動のタイムアウト時と履歴からの復元時は送信ボタンを通常表示に戻す
    *
    * @param props 書き込みフォームのProps
    * @param fields 入力値と操作
    * @param upload 画像アップロードの状態と操作
    * @return 送信処理と表示状態のHookResult
    */
  def usePostingSubmit(props: PostingForm.Props, fields: PostingFields, upload: ImgurUpload): HookResult[PostingSubmit] = {
    for {
      phase <- useState[SubmitPhase](SubmitPhase.Ready)
      action <- useActionStateAsync[AsyncCallback, SubmitResult, dom.FormData](
        submitAction(props, fields, upload, phase.setState)(_, _),
        SubmitResult.Idle
      )
      ready <- useState(false)
      _ <- useEffectOnMount(CallbackTo {
        ready.setState(true).runNow()
        val onPageShow: js.Function1[dom.PageTransitionEvent, Unit] = event => {
          if event.persisted then phase.setState(SubmitPhase.Ready).runNow()
        }
        dom.window.addEventListener("pageshow", onPageShow)
        Callback(dom.window.removeEventListener("pageshow", onPageShow))
      })
      _ <- useEffectWithDeps(phase.value) {
        case SubmitPhase.Leaving =>
          CallbackTo {
            val timer = dom.window.setTimeout(() => phase.setState(SubmitPhase.Ready).runNow(), LeaveTimeout.toMillis.toDouble)
            Callback(dom.window.clearTimeout(timer))
          }
        // Leaving の分岐と同じく、cleanup を返す CallbackTo[Callback] にする
        case SubmitPhase.Ready => CallbackTo(Callback.empty)
      }
    } yield {
      // SSR・hydration では通常の POST 先を出し、マウント後に関数 action へ切り替える（JS 無しでも投稿できる）。
      // 関数 action では method を指定できない（React が補う）ため、切り替え時に外す。
      val tag: TagMod =
        if ready.value then ^.action ==> ((fd: dom.FormData) => action.dispatch(fd))
        else TagMod(^.action := "/test/bbs.cgi", ^.method := "post")
      PostingSubmit(tag, action.state, phase.value)
    }
  }
}
