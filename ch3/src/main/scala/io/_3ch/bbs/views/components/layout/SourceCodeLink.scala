package io._3ch.bbs.views.components.layout

import io._3ch.bbs.BuildInfo
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/** 稼働中の版に対応するソースコードへのリンク（AGPL-3.0 第13条） */
object SourceCodeLink {
  private val ShortVersionLength = 7

  /** 変更のない既知の版はその版のツリー、それ以外はリポジトリのトップを指す */
  def href(repositoryUrl: String, version: String, modified: Boolean): String =
    if (version.isEmpty || modified) repositoryUrl else s"${repositoryUrl.stripSuffix("/")}/tree/$version"

  def label(version: String, modified: Boolean): String =
    if (version.isEmpty) "ソースコード"
    else s"ソースコード (${version.take(ShortVersionLength)}${if modified then "+" else ""})"

  final val Component = ScalaFnComponent[Unit] { _ =>
    <.a(
      ^.className := "source-code-link text-[#06f] hover:underline",
      ^.href := href(BuildInfo.sourceRepositoryUrl, BuildInfo.sourceVersion, BuildInfo.sourceModified),
      label(BuildInfo.sourceVersion, BuildInfo.sourceModified)
    )
  }
}
