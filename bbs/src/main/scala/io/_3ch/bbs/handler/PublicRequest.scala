package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.web.{Request, Response}
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** 公開エンドポイントが受け取るリクエストと実行環境。oldDomain は旧ドメイン（www.3chbbs.com）宛てかどうか */
private[handler] final case class PublicRequest(request: Request, env: WorkerEnv, ctx: ExecutionContext, url: js.Dynamic, path: String, oldDomain: Boolean) {
  /** リクエストヘッダーの値。無ければ空文字列 */
  def header(name: String): String = Option(request.headers.get(name)).getOrElse("")

  /** 200 の応答をエッジキャッシュに保存し、次回以降はキャッシュから返す */
  def cached(work: => Future[Response]): Future[Response] = {
    val cache = js.Dynamic.global.caches.default
    val key = js.Dynamic.newInstance(js.Dynamic.global.Request)(url.toString(), request)
    cache.`match`(key).asInstanceOf[js.Promise[js.Dynamic]].toFuture.flatMap { hit =>
      if PublicSupport.truth(hit) then Future.successful(hit.asInstanceOf[Response]) else work.map { response =>
        val raw = response.asInstanceOf[js.Dynamic]
        if raw.status.asInstanceOf[Int] == 200 then ctx.waitUntil(cache.put(key, raw.applyDynamic("clone")()).asInstanceOf[js.Promise[Unit]])
        response
      }
    }
  }
}

private[handler] object PublicRequest {
  def from(request: Request, env: WorkerEnv, ctx: ExecutionContext): PublicRequest = {
    val url = js.Dynamic.newInstance(js.Dynamic.global.URL)(request.url)
    PublicRequest(request, env, ctx, url, PublicSupport.str(url.pathname), PublicSupport.str(url.hostname) == "www.3chbbs.com")
  }
}
