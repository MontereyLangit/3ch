package io._3ch.bbs.handler

import io._3ch.bbs.model.entity.ThreadStatus
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.external.cloudflare.*
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.service.BoardService
import io._3ch.common.model.BoardId
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.concurrent.Future

/** 公開エンドポイントに共通する応答・R2 読み出し・JS 値の変換 */
private[handler] object PublicSupport {
  def str(v: js.Any): String = js.Dynamic.global.String(v).asInstanceOf[String]
  def truth(v: js.Any): Boolean = js.Dynamic.global.Boolean(v).asInstanceOf[Boolean]
  def trim(v: String): String = v.asInstanceOf[js.Dynamic].trim().asInstanceOf[String]
  def error(e: Throwable): String = e match {
    case x: js.JavaScriptException => str(x.exception.asInstanceOf[js.Any])
    case _                         => e.toString
  }
  def notFound(path: String): Response =
    Responses.response(PublicText.respond404(path), 404, js.Dictionary("content-type" -> "text/html;charset=UTF-8"))
  def failed(message: String): Response =
    Responses.response(PublicText.respond500(message), 500, js.Dictionary("content-type" -> "text/html;charset=UTF-8"))

  /** 処理中の例外を 500 の応答に変える */
  def guard(path: String)(f: => Future[Response]): Future[Response] = Future.unit.flatMap(_ => f).recover { case e =>
    failed(s"$path Error -> ${error(e)}")
  }

  /**
    * 指定した状態のスレッドキーを取得します
    *
    * 板IDの形式が不正な場合は空
    *
    * @param e Workersの実行環境
    * @param bbs 板ID
    * @param statuses 状態
    * @return スレッドキー
    */
  def threadKeys(e: WorkerEnv, bbs: String, statuses: ThreadStatus*): Future[Set[String]] = BoardId.create(bbs).fold(
    _ => Future.successful(Set.empty),
    board =>
      Future.traverse(statuses)(status => BoardService.threadKeys(ServiceDependencies.board(e)).run((board, status)))
        .map(_.flatten.map(_.value.toString).toSet)
  )

  /** headline.txt の 1 行として使えるか（5 項目以上で、板 ID の形式と板名の有無を見る） */
  def validHead(f: Array[String]): Boolean = f.length >= 5 && f(0).matches("^[a-zA-Z0-9\\-_]+$") && f(1).nonEmpty

  /** R2 のテキストを読む。無ければ None */
  def read(e: WorkerEnv, file: String): Future[Option[String]] =
    e.ch3www.get(file).toFuture.flatMap(o => if o == null then Future.successful(None) else o.text().toFuture.map(Option(_)))

  /**
    * 秒単位の文字列を日時に変換します
    *
    * 数値として読めない場合は無効な日時（Invalid Date）
    *
    * @param s 秒単位のUNIX時刻
    * @param parse trueならparseInt、falseならNumberで数値に変換
    * @return 日時
    */
  def parseDate(s: String, parse: Boolean = false): js.Date =
    new js.Date((if parse then js.Dynamic.global.parseInt(s).asInstanceOf[Double] else js.Dynamic.global.Number(s).asInstanceOf[Double]) *
      1000)
}
