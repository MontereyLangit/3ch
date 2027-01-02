package io._3ch.ch3

import io._3ch.ch3.middleware.{ClientHintsMiddleware, PlainHttpMiddleware}
import io._3ch.ch3.external.web.{Request, Response}
import io._3ch.ch3.views.components.layout.Layout
import japgolly.scalajs.react.facade.React

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

object Main {

  /**
    * HonoX の renderer 向けに HTML ドキュメント全体を組み立てます
    *
    * @param children body に置く子要素
    * @param title ページタイトル
    * @param clientScriptSrc クライアント JS の URL
    * @return html 要素
    */
  @JSExportTopLevel("renderLayout", "server")
  def renderLayout(
      children: js.Any,
      title: js.UndefOr[String],
      clientScriptSrc: String
  ): React.Element =
    Layout.render(children, title, clientScriptSrc)

  /** HTTPSへ転送する要求なら、その応答を返す */
  @JSExportTopLevel("redirectToHttps", "server")
  def redirectToHttps(request: Request): js.UndefOr[Response] = PlainHttpMiddleware.redirect(request).orUndefined

  /** 本文と状態を保ったまま応答を複製し、変更できるヘッダーに Client Hints を付ける */
  @JSExportTopLevel("acceptClientHints", "server")
  def acceptClientHints(response: Response): Response = ClientHintsMiddleware.accept(response)
}
