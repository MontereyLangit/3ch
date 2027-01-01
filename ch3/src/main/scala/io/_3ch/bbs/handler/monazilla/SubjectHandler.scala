package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.model.entity.ThreadStatus
import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.handler.{DomainMigration, PublicRequest, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.service.BoardService
import io._3ch.common.model.BoardId
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * スレッド一覧（subject.txt）ハンドラ
  */
private[bbs] object SubjectHandler {

  /**
    * 板のスレッド一覧
    *
    * 全板共通スレを含む板のスレッド一覧（/板ID/subject.txt）をShift_JISで返します
    * 旧ドメイン宛てのリクエストには移行案内のスレッドを追加
    * 板IDが不正 -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> スレッド一覧 | 失敗 -> エラー)
    */
  @route("[bbs]/subject.txt")
  @JSExportTopLevel("boardSubjectHandler", "server")
  def board(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveBoard)

  private def serveBoard(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/subject.txt") {
    BoardId.create(bbs).fold(
      _ => Future.successful(notFound(req.path)),
      boardId =>
        BoardService.mergedSubjects(ServiceDependencies.board(req.env)).run(boardId).map { listing =>
          val body = if listing.subjects.value.isEmpty then "" else listing.subjects.toString
          Responses.revised(
            if req.oldDomain then DomainMigration.subject(body) else body,
            listing.changedAt,
            req.header("if-modified-since"),
            Seq("Cache-Control" -> "public, max-age=5, s-maxage=1")
          )
        }
    )
  }

  /**
    * ヘッドライン
    *
    * 全板のヘッドライン（/headline/subject.txt）をUTF-8で返します
    * 削除済みのスレッドと形式の不正な行は除外
    * headline.txtが存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> ヘッドライン | 失敗 -> エラー)
    */
  @route("headline/subject.txt")
  @JSExportTopLevel("headlineSubjectHandler", "server")
  def headline(c: HonoContextFacade): js.Promise[Response] = serveHeadline(PublicRequest.from(c)).toJSPromise

  private def serveHeadline(req: PublicRequest): Future[Response] = guard("headline.txt") {
    read(req.env, "headline.txt").flatMap {
      case None       => Future.successful(notFound("headline.txt"))
      case Some(text) =>
        val rows = text.split("\n", -1)
        val modified = if rows.length > 1 then parseDate(rows(0), true) else new js.Date()
        val lines = rows.drop(1).map(row => trim(row).split("<>", -1)).filter(validHead)
        lines.foldLeft(Future.successful("")) { (acc, f) =>
          acc.flatMap(s =>
            threadKeys(req.env, f(0), ThreadStatus.Stopped, ThreadStatus.Deleted).map(removed =>
              s"$s${if removed.contains(f(3)) then "" else s"${f.take(5).mkString("<>")}\n"}"
            )
          )
        }.map(text => Responses.plain(text, "plain", modified = modified, extra = Seq("cache-control" -> "no-store")))
    }
  }
}
