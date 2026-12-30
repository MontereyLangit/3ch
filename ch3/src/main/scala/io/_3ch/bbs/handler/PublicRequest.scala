package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.{Request, Response}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** 公開エンドポイントが受け取るリクエストと実行環境。oldDomain は旧ドメイン（www.3chbbs.com）宛てかどうか */
private[handler] final case class PublicRequest(
    request: Request,
    env: WorkerEnv,
    ctx: ExecutionContext,
    url: js.Dynamic,
    path: String,
    oldDomain: Boolean
) {

  /** リクエストヘッダーの値。無ければ空文字列 */
  def header(name: String): String = Option(request.headers.get(name)).getOrElse("")

  /** 200 の応答をエッジキャッシュに保存し、次回以降はキャッシュから返す */
  def cached(work: => Future[Response]): Future[Response] = {
    val cache = js.Dynamic.global.caches.default
    val key = js.Dynamic.newInstance(js.Dynamic.global.Request)(url.toString(), request)
    cache.`match`(key).asInstanceOf[js.Promise[js.Dynamic]].toFuture.flatMap { hit =>
      if PublicSupport.truth(hit) then Future.successful(hit.asInstanceOf[Response])
      else
        work.map { response =>
          val raw = response.asInstanceOf[js.Dynamic]
          if raw.status.asInstanceOf[Int] == 200 then
            ctx.waitUntil(cache.put(key, raw.applyDynamic("clone")()).asInstanceOf[js.Promise[Unit]])
          response
        }
    }
  }
}

private[handler] object PublicRequest {

  /** 板 ID のパスパラメータの形式 */
  private val BoardPattern = "^[a-zA-Z0-9\\-_]+$"

  def from(request: Request, env: WorkerEnv, ctx: ExecutionContext): PublicRequest = {
    val url = js.Dynamic.newInstance(js.Dynamic.global.URL)(request.url)
    PublicRequest(request, env, ctx, url, PublicSupport.str(url.pathname), PublicSupport.str(url.hostname) == "www.3chbbs.com")
  }

  def from(c: HonoContextFacade): PublicRequest = from(c.request, c.env, c.executionCtx)

  /** パスパラメータの値。形式が pattern（全体一致）に合わなければ None */
  def param(c: HonoContextFacade, name: String, pattern: String): Option[String] = c.req.param(name).toOption.filter(_.matches(pattern))

  /** 板 ID を検証して handler に渡す。形式が違えば、どの route にも一致しなかったときと同じ 404 を返す */
  def withBoard(c: HonoContextFacade)(f: (PublicRequest, String) => Future[Response]): js.Promise[Response] = {
    val req = from(c)
    param(c, "bbs", BoardPattern).fold(Future.successful(PublicSupport.notFound(req.path)))(f(req, _)).toJSPromise
  }

  /** 板 ID と、名前が name のパスパラメータ（形式は pattern）を検証して handler に渡す。形式が違えば 404 */
  def withBoardAnd(
      c: HonoContextFacade,
      name: String,
      pattern: String
  )(f: (PublicRequest, String, String) => Future[Response]): js.Promise[Response] = {
    val req = from(c)
    val params = for {
      bbs <- param(c, "bbs", BoardPattern)
      value <- param(c, name, pattern)
    } yield (bbs, value)
    params.fold(Future.successful(PublicSupport.notFound(req.path)))((bbs, value) => f(req, bbs, value)).toJSPromise
  }
}
