package io._3ch.ch3.views.components.subback

import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js.URIUtils

object BoardSettingsComponent {
  def content(bbs: String, settings: Map[String, String]): VdomElement = {
    <.div(
      <.pre(^.className := "m-0 whitespace-pre-wrap font-mono text-xs", settings.map { case (k, v) => s"$k=$v" }.mkString("\n")),
      <.a(^.href := s"/${URIUtils.encodeURIComponent(bbs)}/SETTING.TXT", "SETTING.TXT")
    )
  }
}
