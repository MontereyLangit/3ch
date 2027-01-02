package io._3ch.bbsclient.islands.components.posting

import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/**
  * Imgurへの画像アップロードの状態と操作
  *
  * @param uploading アップロード中の画像数
  * @param fileKey ファイル選択をリセットするためのキー
  * @param status 状態メッセージ
  * @param isUploading 送信時にアップロード中か判定する処理
  * @param chooseFile 選択した画像のアップロード処理
  * @param setStatus 状態メッセージの更新処理
  */
final case class ImgurUpload(
    uploading: Int,
    fileKey: Int,
    status: String,
    isUploading: () => Boolean,
    chooseFile: ReactEventFromInput => Callback,
    setStatus: String => Callback
)

/**
  * Imgurへの画像アップロード
  */
object ImgurUpload {

  /**
    * 画像アップロードの表示状態
    *
    * @param uploading アップロード中の画像数
    * @param fileKey ファイル選択をリセットするためのキー
    * @param status 状態メッセージ
    */
  private final case class State(uploading: Int, fileKey: Int, status: String)

  /** 画像の送信先URL */
  private val Endpoint = "https://api.imgur.com/3/image"

  /**
    * Imgurへの画像アップロードを管理します
    *
    * @param clientId ImgurのクライアントID
    * @param onLink アップロード成功時に画像URLを受け取る処理
    * @return 画像アップロードの状態と操作のHookResult
    */
  def useImgurUpload(clientId: String, onLink: String => Callback): HookResult[ImgurUpload] = {
    for {
      state <- useState(State(uploading = 0, fileKey = 0, status = ""))
      mounted <- useRef(false)
      uploads <- useRef(mutable.Set.empty[dom.AbortController])
      uploadingNow <- useRef(0)
      onLinkNow <- useRef(onLink)
      _ <- useLayoutEffect(Callback {
        uploadingNow.value = state.value.uploading
        onLinkNow.value = onLink
      })
      _ <- useEffectOnMount(CallbackTo {
        mounted.value = true
        Callback {
          mounted.value = false
          uploads.value.foreach(_.abort())
          uploads.value.clear()
        }
      })
    } yield {
      def done(s: State): State = s.copy(uploading = math.max(0, s.uploading - 1), fileKey = s.fileKey + 1)

      def finish(result: Try[(Boolean, js.Dynamic)]): Callback = {
        val link = result.toOption.collect { case (true, json) =>
          Try(json.data.link).toOption.filter(l => js.typeOf(l) == "string")
        }.flatten
        link match {
          case Some(url) =>
            state.modState(s => done(s.copy(status = "画像をアップロードしました"))) >> Callback.suspend(onLinkNow.value(url.asInstanceOf[String]))
          case None => state.modState(s => done(s.copy(status = "アップロードできません")))
        }
      }

      def start(file: dom.File): Callback = {
        state.modState(s => s.copy(uploading = s.uploading + 1, status = "アップロード中…")) >> Callback {
          val controller = new dom.AbortController()
          uploads.value += controller
          val body = new dom.FormData()
          body.append("image", file)
          val init = new dom.RequestInit {}
          init.method = dom.HttpMethod.POST
          init.headers = js.Dictionary("Authorization" -> s"Client-ID $clientId")
          init.body = body
          init.signal = controller.signal
          Future.delegate(dom.fetch(Endpoint, init).toFuture)
            .flatMap(r => r.json().toFuture.map(json => (r.ok, json.asInstanceOf[js.Dynamic])))
            .onComplete { result =>
              uploads.value -= controller
              if mounted.value && !controller.signal.aborted then finish(result).runNow()
            }
        }
      }

      def setStatus(text: String): Callback = state.modState(_.copy(status = text))

      def chooseFile(e: ReactEventFromInput): Callback = {
        val files = e.target.files
        if files == null || files.length == 0 then Callback.empty
        else {
          val file = files(0)
          if !file.`type`.startsWith("image/") then setStatus("画像ファイルを選んでください") >> state.modState(s => s.copy(fileKey = s.fileKey + 1))
          else start(file)
        }
      }

      ImgurUpload(state.value.uploading, state.value.fileKey, state.value.status, () => uploadingNow.value > 0, chooseFile, setStatus)
    }
  }
}
