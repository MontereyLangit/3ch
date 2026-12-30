package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.domain.posting.GlobalThread
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.handler.{DomainMigration, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * datハンドラ
  */
private[bbs] object DatHandler {

  /**
    * dat出力
    *
    * スレッドのdat（/板ID/dat/スレッドキー.dat）をShift_JISで返します
    * 全板共通スレは、どの板のURLでも共通スレ用の板から取得
    * 旧ドメイン宛てのリクエストには、datに移行案内を付加
    * 編集済みのdatと移行案内を付加したdatでは、RangeとIf-Modified-Sinceを無視
    * 板ID or ファイル名が不正 -> 404
    * datが存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> dat | 失敗 -> エラー)
    */
  @route("[bbs]/dat/[file]")
  @JSExportTopLevel("datHandler", "server")
  def handle(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoardAnd(c, "file", "^[0-9]{10}\\.dat$") { (req, bbs, file) =>
    serve(req, bbs, file.dropRight(4))
  }

  private def serve(req: PublicRequest, bbs: String, key: String): Future[Response] = {
    val canonical = s"/$bbs/dat/$key.dat"
    // 全板共通スレ(924/900始まり)はどの板のURLからでも板924のThread DOを読む。
    val owner = if GlobalThread.kindOf(key).isDefined then GlobalThread.board else bbs
    guard(canonical) {
      val stub = req.env.THREAD_LEGACY_DO.get(req.env.THREAD_LEGACY_DO.idFromName(s"$owner/$key"))
      stub.getPublicData(owner, key).toFuture.map { data =>
        val dat = str(data.dat)
        if !truth(data.dat) then {
          if req.oldDomain && key == DomainMigration.key then
            Responses.plain(
              DomainMigration.dat(bbs),
              "plain",
              "Shift_JIS",
              req.header("range"),
              new js.Date(DomainMigration.modifiedMillis),
              req.header("if-modified-since"),
              Seq("cache-control" -> "no-store")
            )
          else notFound(canonical)
        } else {
          var modified: js.Date = if truth(data.modifiedAt) then new js.Date(data.modifiedAt.asInstanceOf[Double]) else null
          val last = trim(dat).split("\n", -1).last.split("<>", -1).lift(2).getOrElse("")
          val dateMatch = new js.RegExp("(\\d{4}/\\d{2}/\\d{2}\\([日月火水木金土]\\) \\d{2}:\\d{2}:\\d{2})").exec(last)
          if dateMatch != null && modified == null then modified = new js.Date(dateMatch(1).get)
          val edited = truth(data.edited)
          // Last-Modified は秒精度なので、If-Modified-Since との比較も秒に切り捨てた値で行う。
          val lastModified = if modified == null then new js.Date() else new js.Date(js.Math.floor(modified.getTime() / 1000) * 1000)
          Responses.plain(
            if req.oldDomain then DomainMigration.annotateDat(dat, bbs, key) else dat,
            "plain",
            "Shift_JIS",
            if edited || req.oldDomain then "" else req.header("range"),
            lastModified,
            if edited || req.oldDomain then "" else req.header("if-modified-since"),
            Seq("cache-control" -> "no-store", "s-maxage" -> "1", "Accept-Ranges" -> (if req.oldDomain then "none" else "bytes"))
          )
        }
      }
    }
  }
}
