package io._3ch.bbs.handler.monazilla

import io._3ch.bbs.model.entity.ThreadStatus
import hx4s.annotation.route
import io._3ch.bbs.external.hono.HonoContextFacade
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.handler.{PublicRequest, PublicSupport, Responses}
import io._3ch.bbs.handler.PublicSupport.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * 過去ログ一覧ハンドラ
  */
private[bbs] object ArchiveHandler {

  /**
    * unixtime上位4桁別の過去ログ一覧
    *
    * スレッドキーのunixtime上位4桁に対応する過去ログ一覧（/板ID/kako/上位4桁/subject.txt）を返します
    * 削除済みのスレッドと形式の不正な行は除外
    * 板ID or 上位4桁が不正 -> 404
    * 一覧が存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 過去ログ一覧 | 失敗 -> エラー)
    */
  @route("[bbs]/kako/[year]/subject.txt")
  @JSExportTopLevel("archiveYearHandler", "server")
  def year(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoardAnd(c, "year", "^[0-9]{4}$")(serveYear)

  private def serveYear(req: PublicRequest, bbs: String, year: String): Future[Response] = {
    val canonical = s"/$bbs/kako/$year/subject.txt"
    guard(canonical) {
      threadKeys(req.env, bbs, ThreadStatus.Deleted).flatMap { removed =>
        read(req.env, s"$bbs/thread/$year/subject.txt").map {
          case None       => notFound(canonical)
          case Some(text) =>
            val rows = text.split("\n", -1)
            val modified = if rows.length > 1 then parseDate(rows(0)) else new js.Date()
            val fields = rows.drop(1).map(row => trim(row).split("<>", -1))
            val body =
              fields.filter(f => f.length >= 6 && f(0).matches("^[0-9]{10}$") && !removed.contains(f(0))).map(_.take(6).mkString("<>") +
                "\n").mkString
            Responses.plain(body, "plain", modified = modified, since = "", extra = Seq("cache-control" -> "no-store"))
        }
      }
    }
  }

  /**
    * 過去ログのunixtime上位4桁一覧
    *
    * 過去ログのunixtime上位4桁の一覧（/板ID/kako/subject.txt）を返します
    * 形式の不正な行は除外
    * 板IDが不正 -> 404
    * 一覧が存在しない -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> unixtime上位4桁の一覧 | 失敗 -> エラー)
    */
  @route("[bbs]/kako/subject.txt")
  @JSExportTopLevel("archiveYearsHandler", "server")
  def years(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoard(c)(serveYears)

  private def serveYears(req: PublicRequest, bbs: String): Future[Response] = {
    val canonical = s"/$bbs/kako/subject.txt"
    req.cached {
      guard(canonical) {
        read(req.env, s"$bbs/thread/subject.txt").map {
          case None       => notFound(canonical)
          case Some(text) =>
            val rows = text.split("\n", -1)
            val modified = if rows.length > 1 then parseDate(rows(0)) else new js.Date()
            val fields = rows.drop(1).map(row => trim(row).split("<>", -1))
            val body =
              fields.filter(f => f.length >= 2 && f(0).matches("^[0-9]{4}$") && f(1).matches("^[0-9]{10}$")).map(_.take(2).mkString("<>") +
                "\n").mkString
            Responses.plain(
              body,
              "plain",
              modified = modified,
              since = req.header("if-modified-since"),
              extra = Seq("Cache-Control" -> "public, max-age=86400, s-maxage=86400")
            )
        }
      }
    }
  }
}
