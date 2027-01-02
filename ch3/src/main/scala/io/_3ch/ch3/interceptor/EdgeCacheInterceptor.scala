package io._3ch.ch3.interceptor

import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 応答をCloudflareのエッジキャッシュに保存するInterceptor
  */
object EdgeCacheInterceptor {

  /**
    * 200の応答をエッジキャッシュに保存し、次回以降はキャッシュから返します
    *
    * @param c リクエストコンテキスト
    * @param work キャッシュがない場合の処理
    * @return 応答
    */
  def cached(c: HonoContextFacade)(work: => Future[Response]): Future[Response] = {
    val cache = js.Dynamic.global.caches.default
    val key = js.Dynamic.newInstance(js.Dynamic.global.Request)(new URL(c.request.url).toString, c.request)
    cache.`match`(key).asInstanceOf[js.Promise[js.UndefOr[Response]]].toFuture.flatMap(_.toOption.fold {
      work.map { response =>
        if response.status == 200 then
          c.executionCtx.waitUntil(cache.put(key, response.asInstanceOf[js.Dynamic].applyDynamic("clone")()).asInstanceOf[js.Promise[Unit]])
        response
      }
    }(Future.successful))
  }
}
