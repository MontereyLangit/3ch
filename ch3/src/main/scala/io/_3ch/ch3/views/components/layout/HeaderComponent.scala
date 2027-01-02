package io._3ch.ch3.views.components.layout

import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.common.islands.{MenuBoardProps, SiteHeaderProps}
import japgolly.scalajs.react.ScalaFnComponent

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * 共通ヘッダー
  *
  * 左メニューの板一覧はサーバーが描画し、動作はislandが行う
  */
object HeaderComponent {

  /** 左メニューに出す板を受け取って描画するコンポーネント */
  final val Component = ScalaFnComponent[Vector[BoardMenuEntry]](menu => IslandComponents.SiteHeaderJs(islandProps(menu)))

  /**
    * islandに渡すpropsを作ります
    *
    * @param menu 掲載順の板
    * @return props
    */
  def islandProps(menu: Vector[BoardMenuEntry]): SiteHeaderProps = new SiteHeaderProps {
    val boards = menu.map { entry =>
      new MenuBoardProps {
        val url = s"/${entry.boardId.value}/"
        val title = entry.title
      }
    }.toJSArray
  }
}
