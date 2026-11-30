package io._3ch.bbs.handler

import hx4s.hono.ExecutionContext
import io._3ch.bbs.external.cloudflare.*
import io._3ch.bbs.external.web.{Request, Response}
import io._3ch.bbs.handler.monazilla.*
import io._3ch.common.routes.RouteTable
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

//TODO: 3chiko.html spaをhonoxのssr化（3chiko.htmlはwebclient=3chiko場合のみ）

/** 公開エンドポイントの振り分け。各エンドポイントの処理は monazilla/ と LegacyFrontend が持つ */
object PublicRoutes {
  def fetch(r: Request, e: WorkerEnv, ctx: ExecutionContext): js.Promise[Response] = {
    val req = PublicRequest.from(r, e, ctx)
    val path = req.path
    val result: Future[Response] = if path == "/admin" || path.startsWith("/admin/") then AdminHandler.handle(r, e).toFuture
    // トップページ (3chiko.html)
    else if path == "/" then LegacyFrontend.view(req)
    // read.cgi スレ表示 (3chiko.html)
    else if new js.RegExp("^/test/read\\.cgi/[a-zA-Z0-9\\-_]+/[0-9]{10}/$").test(path) then LegacyFrontend.view(req)
    // 過去ログ倉庫 (3chiko.html)。subject.txt系のAPIはRouteTable経由で、下の(archive/archives)が別に処理する
    else if new js.RegExp("^/[a-zA-Z0-9\\-_]+/kako(/.*)?$").test(path) && !path.endsWith("/subject.txt") then LegacyFrontend.view(req)
    else if new js.RegExp("^/test/(sub)?bbs.cgi").test(path) then Posting.entry(r, e).toFuture
    else if path == "/auth.js" then Future.successful(Responses.response("/* test */", headers = js.Dictionary("content-type" -> "application/javascript;charset=UTF-8")))
    else if path == "/bbsmenu.html" then BbsMenuHandler.handle(req)
    else if path == "/headline/subject.txt" then SubjectHandler.headline(req)
    else {
      val route = RouteTable.publicPatterns.iterator.map { (kind, regex) => (kind, new js.RegExp(regex).exec(path)) }.find(_._2 != null)
      route match {
        case None => Future.successful(PublicSupport.notFound(path))
        case Some((kind, matched)) =>
          val bbs = matched(1).get
          kind match {
            case "dat" => DatHandler.handle(req, bbs, matched(2).get)
            case "subject" => SubjectHandler.board(req, bbs)
            case "archive" => ArchiveHandler.year(req, bbs, matched(2).get)
            case "archives" => ArchiveHandler.years(req, bbs)
            case "head" => BoardFileHandler.head(req, bbs)
            case "settings" => BoardFileHandler.settings(req, bbs)
            case _ => Future.successful(PublicSupport.notFound(path))
          }
      }
    }
    result.toJSPromise
  }
}
