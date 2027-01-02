package io._3ch.ch3.handler.monazilla

import hx4s.annotation.route
import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.interceptor.{EdgeCacheInterceptor, ErrorResponseInterceptor}
import io._3ch.ch3.util.{ErrorResponses, Responses}
import io._3ch.ch3.service.ArchiveListService

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 過去ログ一覧ハンドラ
  */
private[ch3] object ArchiveHandler {

  /** 板IDのパスパラメータの形式 */
  private val BoardPattern = "[a-zA-Z0-9\\-_]+"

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
  def year(c: HonoContextFacade): js.Promise[Response] = {
    val path = new URL(c.request.url).pathname
    val target = for {
      bbs <- c.req.param("bbs").toOption.filter(_.matches(BoardPattern))
      band <- c.req.param("year").toOption.filter(_.matches("[0-9]{4}"))
    } yield (bbs, band)
    target.fold(Future.successful(ErrorResponses.notFound(path))) { found =>
      ErrorResponseInterceptor.guard(path) {
        ArchiveListService.listThreads(ServiceDependencies.archiveList(c.env)).run(found)
          .map(_.fold(ErrorResponses.notFound(path))(respond(_, "", "no-store")))
      }
    }.toJSPromise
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
  def years(c: HonoContextFacade): js.Promise[Response] = {
    val path = new URL(c.request.url).pathname
    c.req.param("bbs").toOption.filter(_.matches(BoardPattern)).fold(Future.successful(ErrorResponses.notFound(path))) { bbs =>
      EdgeCacheInterceptor.cached(c)(ErrorResponseInterceptor.guard(path) {
        ArchiveListService.listBands(ServiceDependencies.archiveList(c.env)).run(bbs).map(_.fold(ErrorResponses.notFound(path)) {
          respond(_, c.req.header("If-Modified-Since").getOrElse(""), "public, max-age=86400, s-maxage=86400")
        })
      })
    }.toJSPromise
  }

  private def respond(listing: ArchiveListService.Listing, since: String, cacheControl: String): Response = Responses.plain(
    listing.text,
    "plain",
    modified = listing.updatedAt.fold(new js.Date())(seconds => new js.Date(seconds * 1000d)),
    since = since,
    extra = Seq("Cache-Control" -> cacheControl)
  )
}
