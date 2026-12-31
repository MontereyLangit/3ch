package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.*
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.handler.federation.FederationHandler
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

//TODO: 3chiko.html spaをhonoxのssr化（3chiko.htmlはwebclient=3chiko場合のみ）

/** ファイルルートに一致しなかった公開リクエストの振り分け（管理画面、3chiko.html、投稿、WebFingerとNodeInfo、auth.js）。専ブラ向けエンドポイントは handler/monazilla の route が受ける */
object PublicRoutes {

  /**
    * 公開リクエストの振り分け
    *
    * パスに対応するハンドラを呼び出します
    * 対応するハンドラがない -> 404
    *
    * @param r リクエスト
    * @param e Workersの実行環境
    * @param ctx Workersの実行コンテキスト
    * @return Promise(成功 -> 各ハンドラのレスポンス | 失敗 -> エラー)
    */
  def dispatch(r: Request, e: WorkerEnv, ctx: ExecutionContext): js.Promise[Response] = {
    val req = PublicRequest.from(r, e, ctx)
    val path = req.path
    val result: Future[Response] = if path == "/admin" || path.startsWith("/admin/") then AdminHandler.dispatch(r, e).toFuture
    // トップページ (3chiko.html)
    else if path == "/" then LegacyFrontend.serve(req)
    // read.cgi スレ表示 (3chiko.html)
    else if new js.RegExp("^/test/read\\.cgi/[a-zA-Z0-9\\-_]+/[0-9]{10}/$").test(path) then LegacyFrontend.serve(req)
    // 過去ログ倉庫 (3chiko.html)。kako の subject.txt は専用の route が先に受ける
    else if new js.RegExp("^/[a-zA-Z0-9\\-_]+/kako(/.*)?$").test(path) && !path.endsWith("/subject.txt") then LegacyFrontend.serve(req)
    else if new js.RegExp("^/test/(sub)?bbs.cgi").test(path) then Posting.bbscgi(r, e, ctx).toFuture
    else if path == "/.well-known/webfinger" then FederationHandler.webfinger(r, e)
    else if path == "/.well-known/nodeinfo" then FederationHandler.nodeInfoLinks(e)
    else if path == "/nodeinfo/2.1" then FederationHandler.nodeInfo(e)
    else if path == "/auth.js" then
      Future.successful(Responses.response("/* test */", headers = js.Dictionary("content-type" -> "application/javascript;charset=UTF-8")))
    else Future.successful(PublicSupport.notFound(path))
    result.toJSPromise
  }
}
