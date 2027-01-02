package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.islands.components.subback.ThreadList
import io._3ch.ch3.common.islands.ThreadListProps

import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * スレッド一覧のIsland
  */
object ThreadListIsland {

  /**
    * スレッド一覧のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.ThreadListProps]("thread-list")
  @JSExportTopLevel("ThreadListJs", "island-thread-list")
  def threadList(): IslandExport[ThreadListProps] = IslandExport("ThreadListJs", ThreadListProps.fields)(ThreadList.render)
}
