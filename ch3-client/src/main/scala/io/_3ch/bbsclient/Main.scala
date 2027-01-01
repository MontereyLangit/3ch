package io._3ch.bbsclient

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.islands.*
import io._3ch.common.islands.{BbsMenuProps, BoardDetailsProps, PostingFormProps, SiteHeaderProps, ThreadListProps, ThreadViewProps}

import scala.scalajs.js.annotation.JSExportTopLevel

object SiteHeaderEntry {
  @islands[io._3ch.common.islands.SiteHeaderProps]("site-header")
  @JSExportTopLevel("SiteHeaderJs", "island-site-header")
  def siteHeader(): IslandExport[SiteHeaderProps] = IslandExport("SiteHeaderJs", SiteHeaderProps.fields)(SiteHeaderIsland.render)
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

object ThreadViewEntry {
  @islands[io._3ch.common.islands.ThreadViewProps]("thread-view")
  @JSExportTopLevel("ThreadViewJs", "island-thread-view")
  def threadView(): IslandExport[ThreadViewProps] = IslandExport("ThreadViewJs", ThreadViewProps.fields)(ThreadViewIsland.render)
}

object BbsMenuEntry {
  @islands[io._3ch.common.islands.BbsMenuProps]("bbs-menu")
  @JSExportTopLevel("BbsMenuJs", "island-bbs-menu")
  def bbsMenu(): IslandExport[BbsMenuProps] = IslandExport("BbsMenuJs", BbsMenuProps.fields)(BbsMenuIsland.render)
}
