package io._3ch.ch3.handler.monazilla

import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.model.posting.DomainMigration
import io._3ch.ch3.util.{ErrorResponses, Responses}
import hx4s.annotation.route
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.interceptor.ErrorResponseInterceptor
import io._3ch.ch3.service.{ArchiveListService, BoardService}
import io._3ch.ch3.common.model.BoardId
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/**
  * スレッド一覧（subject.txt）ハンドラ
  */
private[ch3] object SubjectHandler {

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
  def board(c: HonoContextFacade): js.Promise[Response] = {
    val url = new URL(c.request.url)
    c.req.param("bbs").toOption.flatMap(BoardId.create(_).toOption).fold(Future.successful(ErrorResponses.notFound(url.pathname))) { bbs =>
      ErrorResponseInterceptor.guard(url.pathname) {
        BoardService.mergedSubjects(ServiceDependencies.board(c.env)).run(bbs).map { listing =>
          val body = if listing.subjects.value.isEmpty then "" else listing.subjects.toString
          Responses.revised(
            if DomainMigration.isOldHost(url.hostname) then DomainMigration.subject(body) else body,
            listing.changedAt,
            c.req.header("If-Modified-Since").getOrElse(""),
            Seq("Cache-Control" -> "public, max-age=5, s-maxage=1")
          )
        }
      }
    }.toJSPromise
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
  def headline(c: HonoContextFacade): js.Promise[Response] = ErrorResponseInterceptor.guard("headline.txt") {
    ArchiveListService.listHeadline(ServiceDependencies.archiveList(c.env)).map(_.fold(ErrorResponses.notFound("headline.txt")) { listing =>
      Responses.plain(
        listing.text,
        "plain",
        modified = listing.updatedAt.fold(new js.Date())(seconds => new js.Date(seconds * 1000d)),
        extra = Seq("cache-control" -> "no-store")
      )
    })
  }.toJSPromise
}
