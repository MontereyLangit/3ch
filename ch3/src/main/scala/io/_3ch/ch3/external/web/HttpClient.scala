package io._3ch.ch3.external.web

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.JSGlobal
import scala.util.control.NonFatal

/**
  * グローバルの `fetch`
  */
@js.native
@JSGlobal("fetch")
private object GlobalFetch extends js.Object {
  def apply(url: String, init: js.Object): js.Promise[Response] = js.native
}

/**
  * HTTPの応答
  *
  * @param status 状態コード
  * @param body 本文
  */
final case class HttpReply(status: Int, body: String)

/**
  * 外部サービスへのHTTP要求
  *
  * 通信の失敗、タイムアウト、2xx以外の応答はどれもNoneにする
  */
object HttpClient {

  /** 応答を待つ時間（ミリ秒） */
  private val Timeout = 10000

  /**
    * GETで本文を取得します
    *
    * @param url URL
    * @return 応答の本文
    */
  def fetchText(url: String): Future[Option[String]] = send(url, js.Dynamic.literal(method = "GET"))

  /**
    * フォーム形式で送信し、応答の本文を受け取ります
    *
    * @param url URL
    * @param fields 項目名と値
    * @return 応答の本文
    */
  def submitForm(url: String, fields: Seq[(String, String)]): Future[Option[String]] = send(
    url,
    js.Dynamic.literal(
      method = "POST",
      headers = js.Dictionary("Content-Type" -> "application/x-www-form-urlencoded"),
      body = encodeQuery(fields)
    )
  )

  /**
    * JSONを送信し、応答の本文を受け取ります
    *
    * @param url URL
    * @param fields 項目名と値
    * @return 応答の本文
    */
  def submitJson(url: String, fields: js.Dictionary[String]): Future[Option[String]] = send(
    url,
    js.Dynamic.literal(method = "POST", headers = js.Dictionary("Content-Type" -> "application/json"), body = js.JSON.stringify(fields))
  )

  /**
    * ヘッダーを指定して要求を送り、2xx以外も含む応答を受け取ります
    *
    * 本文が長すぎる応答はNone
    *
    * @param method HTTPメソッド
    * @param url URL
    * @param headers ヘッダー
    * @param body 本文
    * @param maxLength 応答の本文の最大のバイト数
    * @return 応答
    */
  def exchange(
      method: String,
      url: String,
      headers: Seq[(String, String)],
      body: Option[String],
      maxLength: Int
  ): Future[Option[HttpReply]] = {
    val init = js.Dynamic.literal(method = method, headers = js.Dictionary(headers*))
    body.foreach(text => init.updateDynamic("body")(text))
    request(url, init).flatMap { response =>
      val length = Option(response.headers.get("content-length")).flatMap(_.toLongOption).getOrElse(0L)
      if (length > maxLength) Future.successful(None)
      else response.text().toFuture.map(text => Option.when(text.length <= maxLength)(HttpReply(response.status, text)))
    }.recover { case NonFatal(_) => None }
  }

  /**
    * クエリ文字列にします
    *
    * @param fields 項目名と値
    * @return クエリ文字列
    */
  def encodeQuery(fields: Seq[(String, String)]): String =
    fields.map { case (name, value) => s"$name=${js.URIUtils.encodeURIComponent(value)}" }.mkString("&")

  private def send(url: String, init: js.Dynamic): Future[Option[String]] = request(url, init).flatMap { response =>
    if (response.status >= 200 && response.status < 300) response.text().toFuture.map(Option(_))
    else Future.successful(None)
  }.recover { case NonFatal(_) => None }

  private def request(url: String, init: js.Dynamic): Future[Response] = Future.unit.flatMap { _ =>
    // リダイレクトを追うと、確かめたホスト以外に認証情報を送るおそれがある
    init.updateDynamic("redirect")("manual")
    init.updateDynamic("signal")(js.Dynamic.global.AbortSignal.timeout(Timeout))
    GlobalFetch(url, init.asInstanceOf[js.Object]).toFuture
  }
}
