package io._3ch.bbsclient.account

import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.js
import scala.util.Try

/**
  * アイコンにする画像ファイル
  */
private[bbsclient] object IconFile {

  /** 縦と横の画素数 */
  private val Size = 256

  /**
    * 画像の中央を正方形に切り抜き、縮めてbase64のPNGにします
    *
    * 描き直すので、撮影場所などの情報は残らない
    *
    * @param file 画像ファイル
    * @return base64のPNG（画像として読めなければNone）
    */
  def read(file: dom.File): Future[Option[String]] = {
    val url = dom.URL.createObjectURL(file)
    val image = dom.document.createElement("img").asInstanceOf[dom.HTMLImageElement]
    val result = Promise[Option[String]]()
    def finish(value: => Option[String]): Unit = {
      result.trySuccess(Try(value).toOption.flatten)
      dom.URL.revokeObjectURL(url)
    }
    image.onload = _ => finish(draw(image))
    image.addEventListener("error", (_: dom.Event) => finish(None))
    image.src = url
    result.future
  }

  private def draw(image: dom.HTMLImageElement): Option[String] = {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement]
    canvas.width = Size
    canvas.height = Size
    val side = math.min(image.naturalWidth, image.naturalHeight).toDouble
    Option(canvas.getContext("2d")).filter(_ => side > 0).map { found =>
      val context = found.asInstanceOf[dom.CanvasRenderingContext2D]
      val (left, top) = ((image.naturalWidth - side) / 2, (image.naturalHeight - side) / 2)
      context.drawImage(image, left, top, side, side, 0, 0, Size.toDouble, Size.toDouble)
      canvas.asInstanceOf[js.Dynamic].toDataURL("image/png").asInstanceOf[String].split(",").last
    }
  }
}
