package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.domain.posting.GlobalThread
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.{DomainMigration, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** `/{bbs}/dat/{key}.dat` の配信 */
private[handler] object DatHandler {
  def handle(req: PublicRequest, bbs: String, key: String): Future[Response] = {
    val canonical = s"/$bbs/dat/$key.dat"
    // 全板共通スレ(924/900始まり)はどの板のURLからでも板924のThread DOを読む。
    val owner = if GlobalThread.kindOf(key).isDefined then GlobalThread.board else bbs
    guard(canonical) {
      val stub = req.env.THREAD_DO.get(req.env.THREAD_DO.idFromName(s"$owner/$key"))
      stub.getPublicData(owner, key).toFuture.map { data =>
        val dat = str(data.dat)
        if !truth(data.dat) then {
          if req.oldDomain && key == DomainMigration.key then
            Responses.plain(DomainMigration.dat(bbs), "plain", "Shift_JIS", req.header("range"), new js.Date(DomainMigration.modifiedMillis), req.header("if-modified-since"), Seq("cache-control" -> "no-store"))
          else notFound(canonical)
        } else {
          var modified: js.Date = if truth(data.modifiedAt) then new js.Date(data.modifiedAt.asInstanceOf[Double]) else null
          val last = trim(dat).split("\n", -1).last.split("<>", -1).lift(2).getOrElse("")
          val dateMatch = new js.RegExp("(\\d{4}/\\d{2}/\\d{2}\\([日月火水木金土]\\) \\d{2}:\\d{2}:\\d{2})").exec(last)
          if dateMatch != null && modified == null then modified = new js.Date(dateMatch(1).get)
          val edited = truth(data.edited)
          // Last-Modified は秒精度なので、If-Modified-Since との比較も秒に切り捨てた値で行う。
          val lastModified = if modified == null then new js.Date() else new js.Date(js.Math.floor(modified.getTime() / 1000) * 1000)
          Responses.plain(if req.oldDomain then DomainMigration.annotateDat(dat, bbs, key) else dat, "plain", "Shift_JIS", if edited || req.oldDomain then "" else req.header("range"), lastModified, if edited || req.oldDomain then "" else req.header("if-modified-since"), Seq("cache-control" -> "no-store", "s-maxage" -> "1", "Accept-Ranges" -> (if req.oldDomain then "none" else "bytes")))
        }
      }
    }
  }
}
