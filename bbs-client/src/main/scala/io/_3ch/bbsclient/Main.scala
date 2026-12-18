package io._3ch.bbsclient

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.client.BbsMenuClient
import io._3ch.bbsclient.islands.*
import io._3ch.common.islands.{BoardDetailsProps, PostingFormProps, ThreadListProps}

import scala.scalajs.js.annotation.JSExportTopLevel

object SiteHeaderEntry {
  @islands[scala.scalajs.js.Object]("site-header")
  @JSExportTopLevel("SiteHeaderJs", "island-site-header")
  def siteHeader(): IslandExport[scala.scalajs.js.Object] =
    SiteHeaderIsland.Component.toJsComponent.raw.asInstanceOf[IslandExport[scala.scalajs.js.Object]]
}

object BoardDetailsEntry {
  @islands[io._3ch.common.islands.BoardDetailsProps]("board-details")
  @JSExportTopLevel("BoardDetailsJs", "island-board-details")
  def boardDetails(): IslandExport[BoardDetailsProps] = IslandExport("BoardDetailsJs", BoardDetailsProps.fields)(BoardDetailsIsland.render)
}

object PostingFormEntry {
  @islands[io._3ch.common.islands.PostingFormProps]("posting-form")
  @JSExportTopLevel("PostingFormJs", "island-posting-form")
  def postingForm(): IslandExport[PostingFormProps] = IslandExport("PostingFormJs", PostingFormProps.fields)(PostingFormIsland.render)
}

object ThreadListEntry {
  @islands[io._3ch.common.islands.ThreadListProps]("thread-list")
  @JSExportTopLevel("ThreadListJs", "island-thread-list")
  def threadList(): IslandExport[ThreadListProps] = IslandExport("ThreadListJs", ThreadListProps.fields)(ThreadListIsland.render)
}

object BbsMenuEntry {
  @islands[scala.scalajs.js.Object]("bbs-menu")
  @JSExportTopLevel("BbsMenuJs", "island-bbs-menu")
  def bbsMenu(): IslandExport[scala.scalajs.js.Object] =
    BbsMenuClient.Component.toJsComponent.raw.asInstanceOf[IslandExport[scala.scalajs.js.Object]]
}
