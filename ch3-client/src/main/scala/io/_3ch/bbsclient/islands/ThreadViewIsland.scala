package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.islands.components.thread.ThreadView
import io._3ch.ch3.common.islands.ThreadViewProps

import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * スレッド閲覧画面のIsland
  */
object ThreadViewIsland {

  /**
    * スレッド閲覧画面のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.ThreadViewProps]("thread-view")
  @JSExportTopLevel("ThreadViewJs", "island-thread-view")
  def threadView(): IslandExport[ThreadViewProps] = IslandExport("ThreadViewJs", ThreadViewProps.fields)(ThreadView.render)
}
