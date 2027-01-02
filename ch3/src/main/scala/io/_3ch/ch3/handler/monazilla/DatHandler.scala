package io._3ch.ch3.handler.monazilla

import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.model.posting.DomainMigration
import io._3ch.ch3.util.{ErrorResponses, Responses}
import hx4s.annotation.route
import io._3ch.ch3.model.posting.GlobalThread
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.interceptor.ErrorResponseInterceptor
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.service.DatService
import io._3ch.ch3.common.model.{BoardId, ThreadKey}
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * datハンドラ
  */
private[ch3] object DatHandler {

  /**
    * dat出力
    *
    * スレッドのdat（/板ID/dat/スレッドキー.dat）をShift_JISで返します
    * 全板共通スレは、どの板のURLでも共通スレ用の板から取得
    * 旧ドメイン宛てのリクエストには、datに移行案内を付加
    * 削除か編集をしたレスのあるdatと移行案内を付加したdatでは、RangeとIf-Modified-Sinceを無視
    * 板ID or ファイル名が不正 -> 404
    * datが存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> dat | 失敗 -> エラー)
    */
  @route("[bbs]/dat/[file]")
  @JSExportTopLevel("datHandler", "server")
  def dat(c: HonoContextFacade): js.Promise[Response] = {
    val path = new URL(c.request.url).pathname
    val target = for {
      bbs <- c.req.param("bbs").toOption.filter(_.matches("[a-zA-Z0-9\\-_]+"))
      file <- c.req.param("file").toOption.filter(_.matches("[0-9]{10}\\.dat"))
    } yield (bbs, file.dropRight(4))
    target.fold(Future.successful(ErrorResponses.notFound(path)))((bbs, key) =>
      ErrorResponseInterceptor.guard(path)(serve(c, bbs, key))
    ).toJSPromise
  }

  private def serve(c: HonoContextFacade, bbs: String, key: String): Future[Response] = {
    val url = new URL(c.request.url)
    val isOldHost = DomainMigration.isOldHost(url.hostname)
    def header(name: String): String = c.req.header(name).getOrElse("")
    // 全板共通スレ(924/900始まり)はどの板のURLからでも板924のスレを読む。
    val owner = if GlobalThread.kindOf(key).isDefined then GlobalThread.board else bbs
    val target = for {
      boardId <- BoardId.create(owner)
      threadKey <- ThreadKey.parse(key)
    } yield (boardId, threadKey)
    target.fold(_ => Future.successful(None), DatService.show(ServiceDependencies.dat(c.env)).run).map {
      case None =>
        if isOldHost && key == DomainMigration.key then
          Responses.plain(
            DomainMigration.dat(bbs),
            "plain",
            "Shift_JIS",
            header("Range"),
            new js.Date(DomainMigration.modifiedMillis),
            header("If-Modified-Since"),
            Seq("cache-control" -> "no-store")
          )
        else ErrorResponses.notFound(url.pathname)
      case Some(dat) =>
        val full = dat.rewritten || isOldHost
        Responses.plain(
          if isOldHost then DomainMigration.annotateDat(dat.text, bbs, key) else dat.text,
          "plain",
          "Shift_JIS",
          if full then "" else header("Range"),
          // Last-Modified は秒精度なので、If-Modified-Since との比較も秒に切り捨てた値で行う。
          new js.Date((dat.postedAt / 1000 * 1000).toDouble),
          if full then "" else header("If-Modified-Since"),
          Seq("cache-control" -> "no-store", "Accept-Ranges" -> (if isOldHost then "none" else "bytes"))
        )
    }
  }
}
