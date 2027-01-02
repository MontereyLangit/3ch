package io._3ch.bbsclient.model.thread

import io._3ch.ch3.common.model.SubjectText

import scala.scalajs.js

/**
  * 取得済みレスの番号、ID、返信先ごとの索引
  *
  * @param rows 取得済みのレス
  */
private[bbsclient] final class ThreadRows(val rows: Vector[ThreadRows.Row]) {

  /** レス番号ごとのレス */
  lazy val byNumber: Map[Int, ThreadRows.Row] = rows.map(row => row.number -> row).toMap

  /** 投稿者ごとのレス一覧 */
  lazy val byAuthor: Map[String, Vector[ThreadRows.Row]] = rows.filter(_.id.nonEmpty).groupBy(_.author)

  /** 返信先ごとのレス一覧 */
  lazy val replies: Map[Int, Vector[ThreadRows.Row]] =
    rows.flatMap(row => row.references.map(_ -> row)).groupMap(_._1)(_._2)

  /**
    * ツリー表示で下にぶら下げるレス
    *
    * 最初の返信先が自分より前にあるレスだけを入れる
    * &gt;&gt;1 への返信は、スレ全体への返信とみなして入れない
    */
  lazy val children: Map[Int, Vector[ThreadRows.Row]] =
    rows.flatMap(row => row.references.headOption.filter(n => n > 1 && n < row.number && byNumber.contains(n)).map(_ -> row))
      .groupMap(_._1)(_._2)

  /**
    * レスを指定した条件でフィルタします
    *
    * @param accepts 残すレスの条件
    * @return 残したレス
    */
  def filter(accepts: ThreadRows.Row => Boolean): ThreadRows = new ThreadRows(rows.filter(accepts))

  /**
    * レスを後ろに追加します
    *
    * @param added 追加するレス
    * @return 追加後のレス
    */
  def ++(added: ThreadRows): ThreadRows = new ThreadRows(rows ++ added.rows)
}

/**
  * datの解析とレスの表示形式
  */
private[bbsclient] object ThreadRows {

  /** 本文中の返信先のレス番号 */
  private val Reference = """(?:&gt;|>){2}([1-9][0-9]{0,8})""".r

  /** 8桁のIDと、回線や地域で変わる2桁までの末尾（公開アカウントと連合先のIDは含まない） */
  private val PosterId = """ID:([^\s@]{8})[^\s@]{0,2}(?=\s|$)""".r

  /** datの投稿日時 */
  private val Timestamp = """(\d{4})/(\d\d)/(\d\d)(?:\([^)]+\))? (\d\d):(\d\d):(\d\d)(?:\.\d+)?""".r

  /**
    * 投稿からの経過時間を返します
    *
    * datの日付欄は日本時間として扱う
    * 日時を読み取れない場合は非表示
    *
    * @param date datの日付欄
    * @param now 現在のUNIX時刻（ミリ秒）
    * @return 経過時間の表示文言
    */
  def elapsed(date: String, now: Double): Option[String] = Timestamp.findFirstMatchIn(date).map { m =>
    def part(i: Int) = m.group(i).toInt
    val posted = js.Date.UTC(part(1), part(2) - 1, part(3), part(4) - 9, part(5), part(6), 0)
    val minutes = math.max(0, ((now - posted) / 60000).toInt)
    if minutes == 0 then "たった今"
    else if minutes < 60 then s"${minutes}分前"
    else if minutes < 1440 then s"${minutes / 60}時間前"
    else s"${minutes / 1440}日前"
  }

  private def plain(html: String): String =
    SubjectText.decode(html.trim.replaceAll("(?i) *<br */?> *", "\n").replaceAll("<[^>]*>", ""))

  /**
    * datの1行
    *
    * @param number レス番号
    * @param name 名前欄のHTML
    * @param mail メール欄
    * @param date 日付欄
    * @param id IDと識別子
    * @param message 本文のHTML
    */
  final case class Row(number: Int, name: String, mail: String, date: String, id: String, message: String) {

    /** 同じ投稿者のレスをまとめる値（8桁のIDなら末尾を除き、それ以外はIDと識別子の全体） */
    lazy val author: String = PosterId.findPrefixMatchOf(id).fold(id)(_.group(1))

    /** 本文で参照したレス番号（出現順） */
    lazy val references: Vector[Int] = Reference.findAllMatchIn(message).map(_.group(1).toInt).toVector.distinct

    /**
      * 各行の先頭に &gt; を付けた本文を返します
      *
      * @return 引用文
      */
    def quote: String = plain(message).linesIterator.map(line => s"> $line\n").mkString

    /**
      * HTMLタグを除いたレスを返します
      *
      * @return コピー用のテキスト
      */
    def text: String = {
      val mailText = if mail.isEmpty then "" else s"[$mail]"
      s"$number ：${plain(name)}$mailText：${s"${plain(date)} $id".trim}\n${plain(message)}"
    }
  }

  /**
    * dat の行をレスにします
    *
    * 不正な行は除くが、後の行のレス番号は詰めない
    *
    * @param dat dat の本文
    * @param first 最初の行のレス番号
    * @return レス
    */
  def parse(dat: String, first: Int = 1): ThreadRows = new ThreadRows(dat.linesIterator.zipWithIndex.flatMap { case (line, i) =>
    val fields = line.split("<>", 5)
    Option.when(fields.length == 5) {
      val date = fields(2)
      val split = Timestamp.findPrefixMatchOf(date).map(_.end).getOrElse(date.indexOf(" ID:"))
      val (time, id) = if split < 0 then (date, "") else date.splitAt(split)
      Row(first + i, fields(0), SubjectText.decode(fields(1)), time, SubjectText.decode(id.trim), fields(3))
    }
  }.toVector)
}
