package io._3ch.bbsclient.islands.feed

import io._3ch.common.model.SubjectText

import scala.scalajs.js

/** 取得済みレスの番号、ID、返信先ごとの索引 */
private[islands] final class FeedRows(val rows: Vector[FeedRows.Row]) {
  val byNumber = rows.map(row => row.number -> row).toMap
  val byId = rows.filter(_.id.nonEmpty).groupBy(_.id)
  val replies = rows.flatMap(row => row.references.map(_ -> row)).groupMap(_._1)(_._2)
}

private[islands] object FeedRows {
  private val Reference = """(?:&gt;|>){2}([1-9][0-9]{0,8})""".r
  private val Timestamp = """(\d{4})/(\d\d)/(\d\d)(?:\([^)]+\))? (\d\d):(\d\d):(\d\d)(?:\.\d+)?""".r

  /** dat の日付欄を日本時間として読む。削除済みなど日時がなければ非表示 */
  def elapsed(date: String, now: Double): Option[String] = Timestamp.findFirstMatchIn(date).map { m =>
    def part(i: Int) = m.group(i).toInt
    val posted = js.Date.UTC(part(1), part(2) - 1, part(3), part(4) - 9, part(5), part(6), 0)
    val minutes = math.max(0, ((now - posted) / 60000).toInt)
    if minutes == 0 then "たった今"
    else if minutes < 60 then s"${minutes}分前"
    else if minutes < 1440 then s"${minutes / 60}時間前"
    else s"${minutes / 1440}日前"
  }

  /** dat の1行。表示するときは HTML 欄を DatHtml で処理する */
  final case class Row(number: Int, name: String, mail: String, date: String, id: String, message: String) {
    lazy val references = Reference.findAllMatchIn(message).map(_.group(1).toInt).toVector.distinct
    def quote: String = {
      val text = message.trim.replaceAll("(?i) *<br */?> *", "\n").replaceAll("<[^>]*>", "")
      SubjectText.decode(text).linesIterator.map(line => s"> $line\n").mkString
    }
  }

  def parse(dat: String): FeedRows = new FeedRows(dat.linesIterator.zipWithIndex.flatMap { case (line, i) =>
    val fields = line.split("<>", 5)
    Option.when(fields.length == 5) {
      val date = fields(2)
      val split = Timestamp.findPrefixMatchOf(date).map(_.end).getOrElse(date.indexOf(" ID:"))
      val (time, id) = if split < 0 then (date, "") else date.splitAt(split)
      Row(i + 1, fields(0), SubjectText.decode(fields(1)), time, SubjectText.decode(id.trim), fields(3))
    }
  }.toVector)
}
