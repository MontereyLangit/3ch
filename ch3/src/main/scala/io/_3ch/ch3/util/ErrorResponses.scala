package io._3ch.ch3.util

import io._3ch.ch3.external.web.Response
import io._3ch.ch3.views.ErrorPageText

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
  def notFound(path: String): Response = Responses.response(
    ErrorPageText.respond404(path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")),
    404,
    js.Dictionary("content-type" -> "text/html;charset=UTF-8")
  )
}
