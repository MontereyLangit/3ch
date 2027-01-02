package io._3ch.ch3.handler.auth

import io._3ch.ch3.util.Responses
import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.Response
import io._3ch.ch3.model.auth.AccountIcon
import io._3ch.ch3.repository.impl.AccountIconRepository
import io._3ch.ch3.service.auth.AccountIconService

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 公開するアイコンの画像のハンドラ
  */
object IconHandler {

  /**
    * アイコンの画像
    *
    * 画像を変えると名前も変わるので、長くキャッシュさせます
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> PNG | 無い -> 404)
    */
  @route("auth/icon/[name]/index")
  @JSExportTopLevel("accountIconHandler", "server")
  def view(c: HonoContextFacade): js.Promise[Response] =
    AccountIconService.findImage(AccountIconRepository.findImage(c.env)).run(c.req.param("name").getOrElse("")).map {
      case None        => Responses.response("Not Found", 404)
      case Some(image) => Responses.response(
          image,
          200,
          js.Dictionary(
            "Content-Type" -> "image/png",
            "Cache-Control" -> "public, max-age=31536000, immutable",
            "X-Content-Type-Options" -> "nosniff",
            "Content-Security-Policy" -> "default-src 'none'"
          )
        )
    }.toJSPromise
}
