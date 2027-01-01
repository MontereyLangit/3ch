package io._3ch.bbs.handler

import io._3ch.bbs.external.web.{Response, ResponseInit, TextEncoder}
import io._3ch.bbs.util.SjisEncoding
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array

object Responses {

  /**
    * 内容が変わるまで 304 で済むテキストを、Shift_JISで返します
    *
    * Last-Modified は秒の精度なので、変更と同じ秒の応答では1秒前を出し、その後の変更を次の取得で返す
    *
    * @param text 本文
    * @param changedAt 最後に内容が変わった時刻（Unixミリ秒）
    * @param since If-Modified-Since の値
    * @param extra 追加のヘッダ
    * @return 応答
    */
  def revised(text: String, changedAt: Long, since: String, extra: Seq[(String, String)] = Nil): Response = {
    val changed = changedAt / 1000
    val isSettled = changed < (js.Date.now() / 1000).toLong
    val modified = new js.Date((if isSettled then changed else changed - 1) * 1000d)
    plain(text, "plain", "Shift_JIS", modified = modified, since = if isSettled then since else "", extra = extra)
  }

  def response(body: js.Any, status: Int = 200, headers: js.Dictionary[String] = js.Dictionary.empty[String]): Response = {
    val init = new ResponseInit {}
    init.status = status
    init.headers = headers.asInstanceOf[js.Object]
    new Response(body, init)
  }

  /** 本文を指定の文字コードで返す。Last-Modified は秒の精度なので、since が同じ秒でも range の先に続きがあれば 304 にしない（KB-52）。extra に同名の既存ヘッダがあれば置き換える。extra に同名のヘッダを複数並べたときは、複数とも出す */
  def plain(
      text: String,
      kind: String,
      encoding: String = "UTF-8",
      range: String = "",
      modified: js.Date = new js.Date(),
      since: String = "",
      extra: Seq[(String, String)] = Nil
  ): Response = {
    val sjis = encoding == "Shift_JIS"
    lazy val bytes =
      if sjis then SjisEncoding.encode(text)
      else new TextEncoder().encode(text)
    lazy val size = bytes.length
    // 専ブラは取得済みの末尾の1バイトから求めるので、開始位置が末尾の1バイトより前なら続きがある
    def continues = "bytes=([0-9]{1,9})-".r.unapplySeq(range).flatMap(_.headOption).exists(_.toInt < size - 1)
    val elapsed = new js.Date(since).getTime() - modified.getTime()
    if since.nonEmpty && (elapsed > 0 || elapsed == 0 && !continues) then
      response(null, 304, js.Dictionary("Last-Modified" -> modified.toUTCString()))
    else {
      val headers = js.Dictionary.empty[String]
      val result = if range.nonEmpty then {
        for {
          matched <- Option(new js.RegExp("^bytes=(\\d*)-(\\d*)$").exec(range)).toRight(response("Bad Range Header", 400))
          first = matched(1).get.toDoubleOption
          length = matched(2).get.toDoubleOption
          // 開始位置が無ければ、末尾からのバイト数とみなす
          start = first.getOrElse(length.fold(0d)(n => math.max(0d, size - n)))
          end = first.flatMap(_ => length).getOrElse(size - 1d)
          _ <- Either.cond(
            start < size && start <= end,
            (),
            response("Requested Range Not Satisfiable", 416, js.Dictionary("Content-Range" -> s"bytes */$size"))
          )
        } yield {
          val last = math.min(end, size - 1d).toInt
          val chunk = bytes.asInstanceOf[js.Dynamic].slice(start, last + 1).asInstanceOf[Uint8Array]
          headers("Content-Type") = if sjis then s"text/$kind;charset=Shift_JIS" else s"text/$kind; charset=UTF-8"
          headers("Last-Modified") = modified.toUTCString()
          headers("Content-Length") = chunk.length.toString
          headers("Content-Range") = s"bytes ${start.toInt}-$last/$size"
          headers("Accept-Ranges") = "bytes"
          response(chunk, 206, headers)
        }
      } else {
        headers("content-type") = s"text/$kind;charset=${if sjis then "Shift_JIS" else "UTF-8"}"
        headers("Content-Length") = size.toString
        if kind == "plain" then {
          headers("Last-Modified") = modified.toUTCString()
          headers("Accept-Ranges") = "bytes"
        }
        Right(response(if sjis then bytes else text, 200, headers))
      }
      result.map { ok =>
        extra.map(_._1.toLowerCase).distinct.foreach(ok.headers.delete)
        extra.foreach((name, value) => ok.headers.append(name, value))
        ok
      }.merge
    }
  }
}
