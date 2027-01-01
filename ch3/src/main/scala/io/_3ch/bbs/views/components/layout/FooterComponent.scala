package io._3ch.bbs.views.components.layout

import io._3ch.bbs.BuildInfo
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/** バージョンと更新日を表示する共通フッター */
object FooterComponent {

  /**
    * 稼働中のコミットのソースコードのURLを作ります（AGPL-3.0 第13条）
    *
    * コミットが分かり、コミットしていない変更が無ければそのコミットのツリー、それ以外はリポジトリのトップを指す
    *
    * @param repositoryUrl リポジトリのURL
    * @param version 稼働中のコミット（不明なら空文字）
    * @param modified コミットしていない変更を含むか
    * @return ソースコードのURL
    */
  def sourceUrl(repositoryUrl: String, version: String, modified: Boolean): String =
    if (version.isEmpty || modified) repositoryUrl else s"${repositoryUrl.stripSuffix("/")}/tree/$version"

  final val Component = ScalaFnComponent[Unit] { _ =>
    <.footer(
      ^.className := "mx-2 mt-3 mb-2",
      <.a(^.className := "group-[.board-page]/page:underline", ^.href := "https://github.com/MontereyLangit/3ch", "３ちゃんねる"),
      " - ",
      <.a(
        ^.className := "version font-bold text-[#333]",
        ^.href := sourceUrl(BuildInfo.sourceRepositoryUrl, BuildInfo.sourceVersion, BuildInfo.sourceModified),
        ^.title := "ソースコード",
        s"ver ${BuildInfo.version} ${BuildInfo.updatedDate.replace('-', '/')}"
      ),
      " ",
      <.a(^.className := "font-bold text-[#fe642e]", ^.href := "https://misskey.io/@MontereyLangit", "Monterey Langit ★")
    )
  }
}
