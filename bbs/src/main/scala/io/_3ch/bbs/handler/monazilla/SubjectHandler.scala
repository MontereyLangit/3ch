package io._3ch.bbs.handler.monazilla

import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.{DomainMigration, PublicRequest, PublicSupport, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import io._3ch.bbs.repository.BoardRepository
import io._3ch.common.domain.BoardId
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** `/{bbs}/subject.txt` と `/headline/subject.txt` の配信 */
private[bbs] object SubjectHandler {
  @route("[bbs]/subject.txt")
  @JSExportTopLevel("boardSubjectHandler", "server")
  def board(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveBoard)

  private def serveBoard(req: PublicRequest, bbs: String): Future[Response] = guard(s"/$bbs/subject.txt") {
    BoardId.create(bbs).fold(
      _ => Future.successful(notFound(req.path)),
      boardId =>
        BoardRepository.getMergedSubjects(boardId, req.env).map { subjects =>
          val body = if subjects.value.isEmpty then "" else subjects.toString
          Responses.plain(
            if req.oldDomain then DomainMigration.subject(body) else body,
            "plain",
            "Shift_JIS",
            since = req.header("if-modified-since"),
            extra = Seq("max-age" -> "5", "s-maxage" -> "1")
          )
        }
    )
  }

  @route("headline/subject.txt")
  @JSExportTopLevel("headlineSubjectHandler", "server")
  def headline(c: HonoContextFacade): js.Promise[Response] = serveHeadline(PublicRequest.from(c)).toJSPromise

  private def serveHeadline(req: PublicRequest): Future[Response] = guard("headline.txt") {
    read(req.env, "headline.txt").flatMap {
      case None       => Future.successful(notFound("headline.txt"))
      case Some(text) =>
        val rows = text.split("\n", -1)
        val modified = if rows.length > 1 then date(rows(0), true) else new js.Date()
        val lines = rows.drop(1).map(row => trim(row).split("<>", -1)).filter(validHead)
        lines.foldLeft(Future.successful("")) { (acc, f) =>
          acc.flatMap(s =>
            PublicSupport.board(req.env, f(0)).getRemoved().toFuture.map(removed =>
              s"$s${if removed.contains(f(3)) then "" else s"${f.take(5).mkString("<>")}\n"}"
            )
          )
        }.map(text => Responses.plain(text, "plain", modified = modified, extra = Seq("cache-control" -> "no-store")))
    }
  }
}
