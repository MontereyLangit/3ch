package io._3ch.bbs.handler.posting

import scala.scalajs.js

/** プロトコル golden の 1 ファイル（tests/golden/posting/<name>.json）。Monazilla の外部契約だけを持ち、保存表現を含めない */
final case class ProtocolGolden(
    name: String,
    status: Int,
    headers: Vector[(String, String)],
    body: String,
    bodySjisBase64: Option[String],
    datFrom: Int,
    datTail: Vector[String],
    subject: Vector[String]
)

object ProtocolGolden {

  /** golden に入れるヘッダ。content-length は本文から決まるので入れず、assertContentLength で確かめる */
  val Headers: Set[String] = Set("content-type", "x-threadkey", "x-resnum", "set-cookie")

  /** 識別子のバイト列をそのまま固定する golden。他の golden は識別子を形の検査に置き換える（#58・#74 で変わるため） */
  val IdentifierPinned: Set[String] = Set("create-web", "create-sjis")

  /** 名前欄の識別子を置き換えた目印 */
  val IdentifierMarker = "<識別子>"

  /** ShikibetsuFormat.checked の形（国.県.市 AS-UA）。国の文字列は比べず、区切りの位置と各部の長さだけを見る */
  private val IdentifierShape = """[^.\s]+\.\S{2}\.\S{2} \S{2}-\S{16}""".r

  /** 観測値から golden を作る。thread は `<board>/<threadKey>`。応答が無いとき、dat が改行で終わる実行前の dat への追記でないときは Left */
  def from(name: String, observation: Observation, board: String, threadKey: String): Either[String, ProtocolGolden] = {
    val thread = s"$board/$threadKey"
    val before = observation.datBefore.getOrElse(thread, "")
    for {
      response <- observation.response.left.map(e => s"応答が無い: $e")
      after <- observation.threads.get(thread).map(_.datText).toRight(s"$thread を観測していない")
      _ <- Either.cond(before.isEmpty || before.endsWith("\n"), (), s"$thread の実行前の dat が改行で終わらない")
      _ <- Either.cond(after.startsWith(before), (), s"$thread の dat が実行前の dat で始まらない（追記でない）")
    } yield {
      val datFrom = PostingScenarioKit.lines(before).length + 1
      val tail = PostingScenarioKit.lines(after).drop(datFrom - 1)
      val sjis = response.header("content-type").exists(_.contains("Shift_JIS"))
      ProtocolGolden(
        name = name,
        status = response.status,
        headers = response.headers.filter((k, _) => Headers.contains(k.toLowerCase)),
        body = response.text,
        bodySjisBase64 = Option.when(sjis)(PostingScenarioKit.base64(response.bytes)),
        datFrom = datFrom,
        datTail = if IdentifierPinned.contains(name) then tail else tail.map(maskIdentifier),
        subject = observation.subjects.getOrElse(board, Vector.empty)
      )
    }
  }

  /** 名前欄の最初の `</b>(…)<b>` の括弧内が識別子の形のときだけ目印に置き換える。`★` などの固定の表示は置き換えない */
  def maskIdentifier(line: String): String = {
    val open = "</b>("
    val close = ")<b>"
    val nameEnd = line.indexOf("<>") match {
      case -1 => line.length
      case i  => i
    }
    val start = line.indexOf(open)
    val end = if start < 0 then -1 else line.indexOf(close, start + open.length)
    if start < 0 || end < 0 || end > nameEnd then line
    else {
      val inner = line.substring(start + open.length, end)
      if IdentifierShape.matches(inner) then line.substring(0, start + open.length) + IdentifierMarker + line.substring(end)
      else line
    }
  }

  /** キーの順序を固定し、末尾に改行を 1 つ付けた JSON にする（LF） */
  def render(golden: ProtocolGolden): String = {
    val fields = Seq[(String, js.Any)](
      "name" -> golden.name,
      "status" -> golden.status,
      "headers" -> js.Array(golden.headers.map((k, v) => js.Array(k, v))*),
      "body" -> golden.body
    ) ++ golden.bodySjisBase64.map(b => "bodySjisBase64" -> (b: js.Any)) ++ Seq[(String, js.Any)](
      "datFrom" -> golden.datFrom,
      "datTail" -> js.Array(golden.datTail*),
      "subject" -> js.Array(golden.subject*)
    )
    js.JSON.stringify(js.Dictionary(fields*), null.asInstanceOf[js.Array[js.Any]], 2) + "\n"
  }
}
