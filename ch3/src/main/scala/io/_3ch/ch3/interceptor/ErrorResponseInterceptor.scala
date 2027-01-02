package io._3ch.ch3.interceptor

import io._3ch.ch3.external.web.Response
import io._3ch.ch3.util.Responses
import io._3ch.ch3.views.ErrorPageText

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 公開画面の処理中の例外をエラーの応答に変換するInterceptor
  */
object ErrorResponseInterceptor {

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
    Responses.response(
      ErrorPageText.respond500(s"$path Error -> $reason"),
      500,
      js.Dictionary("content-type" -> "text/html;charset=UTF-8")
    )
  }
}
