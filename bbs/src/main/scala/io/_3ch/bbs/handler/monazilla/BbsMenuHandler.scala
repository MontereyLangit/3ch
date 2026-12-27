package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.PublicRequest
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.rendering.MonazillaRenderer
import io._3ch.bbs.views.BbsMenuView
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** 板一覧（BBSMENU）ハンドラ */
private[bbs] object BbsMenuHandler {

  /**
   * 板一覧（BBSMENU）
   *
   * Webと専用ブラウザで共有する板一覧（/bbsmenu.html）を描画します
   * 文字コードはShift_JIS
   * headline.txtがない場合は404、取得に失敗した場合は500を返す
   * 200のレスポンスはエッジキャッシュに保存
   *
   * @param c リクエストコンテキスト
   * @return 板一覧またはエラーレスポンスを返すPromise
   */
  @route("bbsmenu.html")
  @JSExportTopLevel("bbsMenuHandler", "server")
  def handle(c: HonoContextFacade): js.Promise[Response] = serve(PublicRequest.from(c)).toJSPromise

  private def serve(req: PublicRequest): Future[Response] = req.cached {
    guard("/bbsmenu.html") {
      // v5 captures `lastModified = new Date()` before the R2 fetch below (main.js); mirror that timing.
      val fallback = new js.Date()
      read(req.env, "headline.txt").map {
        case None       => notFound("/bbsmenu.html")
        case Some(text) =>
          val rows = text.split("\n", -1)
          val modified = if rows.length > 1 then date(rows(0), true) else fallback
          val boards = rows.drop(1).map(row => trim(row).split("<>", -1)).filter(validHead).map(f => f(0) -> f(1)).toSeq
          val view = BbsMenuView(boards, modified.asInstanceOf[js.Dynamic].toLocaleString("ja-JP").asInstanceOf[String])
          MonazillaRenderer.respond(
            view,
            modified = modified,
            since = req.header("if-modified-since"),
            extra = Seq("max-age" -> "60", "s-maxage" -> "60")
          )
      }
    }
  }
}
