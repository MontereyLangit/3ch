package io._3ch.bbsclient.islands

import io._3ch.common.domain.{PostingOutcome, PostingPage, PostingResponse}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.callback.AsyncCallback
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.concurrent.duration.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/** 送信結果の表示。Idle は何も表示しない */
private[islands] sealed trait SubmitResult

private[islands] object SubmitResult {
  case object Idle extends SubmitResult
  final case class Error(message: String) extends SubmitResult
  final case class Level(message: String) extends SubmitResult
  final case class Cookie(summary: String, terms: String) extends SubmitResult
  final case class Unknown(message: String) extends SubmitResult
}

/** 送信ボタンの表示用の状態。送信中かどうか（useFormStatus）とは別に持つ */
private[islands] enum SubmitPhase {

  /** 通常（送信中かどうかは useFormStatus で決まる） */
  case Ready

  /** 送信に成功してページの移動を始めた（action は完了している） */
  case Leaving
}

private[islands] object SubmitPhase {
  given Reusability[SubmitPhase] = Reusability.by_==
}

/** formに付けるTagMod（action と、マウント前の method）と、直近の送信結果、送信ボタンの表示用の状態 */
private[islands] final case class PostingSubmit(action: TagMod, result: SubmitResult, phase: SubmitPhase)

private[islands] object PostingSubmit {

  private val UnknownMessage = "書き込みに失敗しました"
  private val NoRedirectMessage = "書き込みは完了しましたが、移動先を取得できませんでした。スレ一覧を再読み込みしてください。"
  private val UploadingMessage = "アップロード中です。完了してから送信してください"

  /** 移動を始めてから、移動しなかったとみなして通常に戻すまでの時間 */
  private val LeaveTimeout: FiniteDuration = 10.seconds

  /** `<br>` を改行として本文を取り出す */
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
   * UTF-8 application/x-www-form-urlencodedでbbs.cgiへPOSTし、応答の分類を返す
   * 失敗は Unrecognized
   */
  private final case class Reply(outcome: PostingOutcome, auth: String, error: String, level: Option[Int] = None)

  private def postForm(payload: String): Future[Reply] = {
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
          Reply(
            if posted then
              outcome match {
                case success: PostingOutcome.Posted => success
                case _                              => PostingOutcome.Posted(None)
              }
            else outcome,
            Option(r.headers.get("x-auth-required")).getOrElse(""),
            Option(r.headers.get("x-post-error")).getOrElse(""),
            Option(r.headers.get("x-phoebe-required")).flatMap(_.toIntOption).filter(_ > 0)
          )
        }
      }
    }.recover { case _ => Reply(PostingOutcome.Unrecognized, "", "") }
  }

  /**
   * 送信ボタンを移動中にしてから navigate で移動する
   * 移動が例外で失敗したら通常に戻し、移動先を取得できなかったときと同じ結果を返す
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
   * form action
   * 成功時は下書きを消し、送信ボタンを移動中にして遷移する（返信は暫定でリロード）
   * 失敗時は入力を残して結果を返す
   */
  private def submitAction(props: PostingFormIsland.Props, fields: PostingFields, upload: ImgurUpload, setPhase: SubmitPhase => Callback)(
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
      val response = postForm(payload).flatMap { first =>
        if first.auth == "login" then
          AuthClient.requestLogin().flatMap { ok =>
            if ok then postForm(payload) else Future.successful(first)
          }
        else Future.successful(first)
      }
      AsyncCallback.fromFuture(response).map {
        case Reply(_, "level", _, level) =>
          SubmitResult.Level(level.orElse(Option.when(props.requiredLevel > 0)(props.requiredLevel)).fold("このスレに書き込むにはLvが足りません")(n =>
            s"Lv${n}以上が必要です"
          ))
        case Reply(_, "login", _, _)                                                => SubmitResult.Error("書き込みには認証・登録が必要です")
        case Reply(PostingOutcome.Rejected(message), _, error, _) if error.nonEmpty => SubmitResult.Error(message)
        case Reply(_, _, error, _) if error.nonEmpty                                =>
          SubmitResult.Error(if error.startsWith("post-rate:") then "しばらく待ってから書き込んでください" else UnknownMessage)
        case Reply(outcome, _, _, _) => outcome match {
            case PostingOutcome.Posted(redirect) =>
              fields.clearPosted.runNow()
              if props.threadKey.isDefined then leave(setPhase)(dom.window.location.reload())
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
  }

  /**
   * 送信の action と結果、送信ボタンの表示用の状態を返す
   * 成功して移動を始めたら Leaving にし、LeaveTimeout たってもページが残っているか bfcache から戻ったら Ready に戻す
   */
  def usePostingSubmit(props: PostingFormIsland.Props, fields: PostingFields, upload: ImgurUpload): HookResult[PostingSubmit] = {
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
