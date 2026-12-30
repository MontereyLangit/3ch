package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.model.posting.GlobalThread
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.handler.{DomainMigration, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.service.DatService
import io._3ch.common.model.{BoardId, ThreadKey}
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
    * 削除済レスのあるdatと移行案内を付加したdatでは、RangeとIf-Modified-Sinceを無視
    * 板ID or ファイル名が不正 -> 404
    * datが存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> dat | 失敗 -> エラー)
    */
  @route("[bbs]/dat/[file]")
  @JSExportTopLevel("datHandler", "server")
  def dat(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoardAnd(c, "file", "^[0-9]{10}\\.dat$") { (req, bbs, file) =>
    serveDat(req, bbs, file.dropRight(4))
  }

  private def serveDat(req: PublicRequest, bbs: String, key: String): Future[Response] = {
    val canonical = s"/$bbs/dat/$key.dat"
    // 全板共通スレ(924/900始まり)はどの板のURLからでも板924のスレを読む。
    val owner = if GlobalThread.kindOf(key).isDefined then GlobalThread.board else bbs
    val target = for {
      boardId <- BoardId.create(owner)
      threadKey <- ThreadKey.parse(key)
    } yield (boardId, threadKey)
    guard(canonical) {
      target.fold(_ => Future.successful(None), DatService.show(ServiceDependencies.dat(req.env)).run).map {
        case None =>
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
        case Some(dat) =>
          val full = dat.rewritten || req.oldDomain
          Responses.plain(
            if req.oldDomain then DomainMigration.annotateDat(dat.text, bbs, key) else dat.text,
            "plain",
            "Shift_JIS",
            if full then "" else req.header("range"),
            // Last-Modified は秒精度なので、If-Modified-Since との比較も秒に切り捨てた値で行う。
            new js.Date((dat.postedAt / 1000 * 1000).toDouble),
            if full then "" else req.header("if-modified-since"),
            Seq("cache-control" -> "no-store", "s-maxage" -> "1", "Accept-Ranges" -> (if req.oldDomain then "none" else "bytes"))
          )
      }
    }
  }
}
