package io._3ch.ch3.handler

import io._3ch.ch3.views.{BoardIndexProps, BoardIndexView, SubbackProps, SubbackView}
import io._3ch.ch3.common.model.{BbsSubjects, BoardId, FeedTab}
import japgolly.scalajs.react.ReactDOMServer
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel

/** Vite 上で板トップとスレッド一覧の実際の SSR と HonoX の hydration を検証する入口 */
object IslandTestExports {

  private def text(raw: js.Dynamic, name: String): String = raw.selectDynamic(name).asInstanceOf[js.UndefOr[String]].getOrElse("")

  private def board(raw: js.Dynamic): BoardId =
    BoardId.create(text(raw, "bbs")).fold(message => throw new IllegalArgumentException(message), identity)

  /**
   * 実際のスレッド一覧のサーバー描画 HTML を返す
   * raw -> title,headText,bbs,subjectText,time,imgurClientId,now,settings
   */
  @JSExportTopLevel("renderSubbackTest", "island-test")
  def renderSubbackTest(raw: js.Object): String = {
    val o = raw.asInstanceOf[js.Dynamic]
    val props = SubbackProps(
      title = text(o, "title"),
      headText = text(o, "headText"),
      bbs = board(o),
      subjects = BbsSubjects.create(text(o, "subjectText")),
      settings = o.settings.asInstanceOf[js.UndefOr[js.Dictionary[String]]].toOption.map(_.toMap).getOrElse(Map.empty),
      query = text(o, "query"),
      sort = text(o, "sort"),
      time = text(o, "time"),
      imgurClientId = text(o, "imgurClientId"),
      now = o.now.asInstanceOf[Double],
      menu = Vector.empty,
      recent = Vector.empty
    )
    ReactDOMServer.renderToString(SubbackView.Component(props))
  }

  /**
   * 実際の板トップのサーバー描画 HTML を返す
   * raw -> title,headText,bbs,subjectText,time,imgurClientId,now
   */
  @JSExportTopLevel("renderBoardIndexTest", "island-test")
  def renderBoardIndexTest(raw: js.Object): String = {
    val o = raw.asInstanceOf[js.Dynamic]
    val props = BoardIndexProps(
      title = text(o, "title"),
      headText = text(o, "headText"),
      bbs = board(o),
      subjects = BbsSubjects.create(text(o, "subjectText")),
      query = text(o, "query"),
      sort = "new",
      tab = FeedTab.Latest,
      time = text(o, "time"),
      imgurClientId = text(o, "imgurClientId"),
      now = o.now.asInstanceOf[Double],
      postCount = 3,
      menu = Vector.empty,
      titlePicture = None
    )
    ReactDOMServer.renderToString(BoardIndexView.Component(props))
  }
}
