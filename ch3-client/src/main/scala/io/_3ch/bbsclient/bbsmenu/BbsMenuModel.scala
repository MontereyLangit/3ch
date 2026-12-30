package io._3ch.bbsclient.bbsmenu

import scala.scalajs.js
import scala.scalajs.js.JSStringOps.*

/** サーバーが返す BBSMENU の DOM から読み取った、板一覧の項目 */
sealed trait MenuNode

object MenuNode {
  final case class Heading(title: String) extends MenuNode
  final case class Link(href: String, label: String) extends MenuNode
  final case class Text(value: String) extends MenuNode
}

final case class Board(href: String, name: String)

/** カテゴリ見出しとその板。見出しより前のリンクは title が None の先頭グループになる */
final case class Category(title: Option[String], boards: Vector[Board])

/** 板一覧全体。notice は最後の見出しより後ろの文（更新日）。boardCount は見出しのあるカテゴリの板の数 */
final case class Menu(categories: Vector[Category], notice: String) {
  def boardCount: Int = categories.filter(_.title.isDefined).map(_.boards.size).sum
}

/** BBSMENU の読み取り、板の絞り込み、カテゴリの開閉。DOM に触れない純粋関数だけを置く */
object BbsMenuModel {

  /** DOM の子の並びを読み取る。見出しで区切り、リンクを板に、空白以外の文を notice にする */
  def parse(nodes: Seq[MenuNode]): Menu = {
    val (groups, notices) = nodes.foldLeft((Vector(Category(None, Vector.empty)), Vector.empty[String])) {
      case ((acc, texts), MenuNode.Heading(title))    => (acc :+ Category(Some(title), Vector.empty), texts)
      case ((acc, texts), MenuNode.Link(href, label)) =>
        val board = Board(href, label)
        val updated = acc match {
          case init :+ last => init :+ last.copy(boards = last.boards :+ board)
          case _            => Vector(Category(None, Vector(board)))
        }
        (updated, texts)
      case ((acc, texts), MenuNode.Text(value)) =>
        val trimmed = value.trim
        (acc, if trimmed.isEmpty then texts else texts :+ trimmed)
    }
    val categories = groups.filter(_.boards.nonEmpty)
    Menu(categories, notices.mkString(" "))
  }

  /** 全角半角・大文字小文字・ひらがなカタカナの違いを無視して比べるための正規形 */
  def normalize(text: String): String = {
    val folded = text.normalize(js.UnicodeNormalizationForm.NFKC).toLowerCase
    folded.map(c => if c >= 'ァ' && c <= 'ヶ' then (c - 0x60).toChar else c)
  }

  /** 空白で区切った語のすべてを、板名か板のパス（URL の最後の階層）が含むなら true。語が無ければ true */
  def matches(board: Board, query: String): Boolean = {
    val terms = normalize(query).split("\\s+").filter(_.nonEmpty)
    val target = normalize(s"${board.name} ${slug(board.href)}")
    terms.forall(target.contains)
  }

  /** https://www.3ch.io/sample/ から sample を取り出す。取り出せなければ空文字 */
  def slug(href: String): String = href.split("/").filter(_.nonEmpty).lastOption.filterNot(_.contains(":")).getOrElse("")

  /** 絞り込み後の板が無いカテゴリは外す。見出しの無い先頭グループ（サイトへのリンク）は絞り込まない。語が無ければそのまま返す */
  def filter(menu: Menu, query: String): Menu = {
    if normalize(query).trim.isEmpty then menu
    else {
      val kept = menu.categories.map(c => if c.title.isEmpty then c else c.copy(boards = c.boards.filter(matches(_, query))))
      menu.copy(categories = kept.filter(_.boards.nonEmpty))
    }
  }

  def toggle(collapsed: Set[String], title: String): Set[String] =
    if collapsed.contains(title) then collapsed - title else collapsed + title

  /** 絞り込み中は、閉じているカテゴリでも一致した板を見せる */
  def isOpen(collapsed: Set[String], title: Option[String], query: String): Boolean =
    title.forall(t => !collapsed.contains(t) || normalize(query).trim.nonEmpty)

  /** localStorage に保存する形式。カテゴリ名は改行を含まないので改行で区切る */
  def encode(collapsed: Set[String]): String = collapsed.toList.sorted.mkString("\n")

  def decode(stored: String): Set[String] = stored.split("\n").filter(_.nonEmpty).toSet
}
