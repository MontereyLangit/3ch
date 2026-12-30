package io._3ch.bbs.views.components.layout

import io._3ch.bbs.generated.IslandComponents
import japgolly.scalajs.react.ScalaFnComponent

import scala.scalajs.js

/** 共通ヘッダー。表示と動作は island が行う */
object HeaderComponent {
  final val Component = ScalaFnComponent[Unit] { _ => IslandComponents.SiteHeaderJs(new js.Object) }
}
