package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.islands.components.feed.FeedView
import io._3ch.ch3.common.islands.FeedProps

import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * フィード画面のIsland
  *
  * 共通ヘッダーとフッターを除く画面全体
  */
object FeedIsland {

  /**
    * フィード画面のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.FeedProps]("feed")
  @JSExportTopLevel("FeedJs", "island-feed")
  def feed(): IslandExport[FeedProps] = IslandExport("FeedJs", FeedProps.fields)(FeedView.render)
}
