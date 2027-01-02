package io._3ch.ch3.middleware

import io._3ch.ch3.external.web.Response
import io._3ch.ch3.util.Responses
import io._3ch.ch3.views.ErrorPageText

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 公開画面に共通するエラーの応答
  */
object ErrorResponses {

  /**
    * 404の応答を返します
    *
    * @param path 要求されたパス（画面に出すのでHTMLエスケープする）
    * @return 404の画面
    */
  def notFound(path: String): Response = html(
    ErrorPageText.respond404(path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")),
    404
  )

  /**
    * 処理中の例外を500の応答に変換します
    *
    * @param path エラーの画面に出すパス
    * @param work 要求の処理
    * @return 処理の応答（例外が起きた場合は500の画面）
    */
  def guard(path: String)(work: => Future[Response]): Future[Response] = Future.unit.flatMap(_ => work).recover { case error =>
    val reason = error match {
      case thrown: js.JavaScriptException => js.Dynamic.global.String(thrown.exception.asInstanceOf[js.Any]).asInstanceOf[String]
      case _                              => error.toString
    }
    html(ErrorPageText.respond500(s"$path Error -> $reason"), 500)
  }

  private def html(body: String, status: Int): Response =
    Responses.response(body, status, js.Dictionary("content-type" -> "text/html;charset=UTF-8"))
}
