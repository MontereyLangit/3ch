package io._3ch.bbs.handler.monazilla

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

/** 過去ログ一覧ハンドラ */
private[bbs] object ArchiveHandler {

  /**
   * スレ帯別の過去ログ一覧
   *
   * 指定したスレ帯（スレッドキーの先頭4桁）の過去ログ一覧（/板ID/kako/スレ帯/subject.txt）を返します
   * 削除済みのスレッドと形式の不正な行は除外
   * 板IDかスレ帯の形式が不正な場合と、一覧がない場合は404を返す
   * 取得に失敗した場合は500を返す
   * エッジキャッシュは不使用
   *
   * @param c リクエストコンテキスト
   * @return 過去ログ一覧またはエラーレスポンスを返すPromise
   */
  @route("[bbs]/kako/[year]/subject.txt")
  @JSExportTopLevel("archiveYearHandler", "server")
  def year(c: HonoContextFacade): js.Promise[Response] = PublicRequest.withBoardAnd(c, "year", "^[0-9]{4}$")(serveYear)

  private def serveYear(req: PublicRequest, bbs: String, year: String): Future[Response] = {
    val canonical = s"/$bbs/kako/$year/subject.txt"
    guard(canonical) {
      PublicSupport.board(req.env, bbs).getRemoved().toFuture.flatMap { removed =>
        read(req.env, s"$bbs/thread/$year/subject.txt").map {
          case None       => notFound(canonical)
          case Some(text) =>
            val rows = text.split("\n", -1)
            val modified = if rows.length > 1 then date(rows(0)) else new js.Date()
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
   * 過去ログのスレ帯一覧
   *
   * 過去ログがあるスレ帯の一覧（/板ID/kako/subject.txt）を返します
   * 形式の不正な行は除外
   * 板IDの形式が不正な場合と、一覧がない場合は404を返す
   * 取得に失敗した場合は500を返す
   * 200のレスポンスはエッジキャッシュに保存
   *
   * @param c リクエストコンテキスト
   * @return スレ帯の一覧またはエラーレスポンスを返すPromise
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
            val modified = if rows.length > 1 then date(rows(0)) else new js.Date()
            val fields = rows.drop(1).map(row => trim(row).split("<>", -1))
            val body =
              fields.filter(f => f.length >= 2 && f(0).matches("^[0-9]{4}$") && f(1).matches("^[0-9]{10}$")).map(_.take(2).mkString("<>") +
                "\n").mkString
            Responses.plain(
              body,
              "plain",
              modified = modified,
              since = req.header("if-modified-since"),
              extra = Seq("max-age" -> "86400", "s-maxage" -> "86400")
            )
        }
      }
    }
  }
}
