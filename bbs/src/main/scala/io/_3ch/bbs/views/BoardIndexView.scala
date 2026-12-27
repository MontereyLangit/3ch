package io._3ch.bbs.views

import io._3ch.bbs.components.{PostingFormComponent, PostingFormProps}
import io._3ch.bbs.components.layout.{FooterComponent, HeaderComponent, RightSidebarComponent, RightSidebarProps, HeaderProps}
import io._3ch.bbs.generated.IslandComponents
import io._3ch.common.domain.account.{Phoebe, SessionView}
import io._3ch.common.domain.{BbsSubjects, BoardId}
import io._3ch.common.islands
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js
import scala.scalajs.js.URIUtils

/**
 * 板top画面のprops
 *
 * @param title 板の表示名
 * @param headText 板の案内文（head.txt）
 * @param bbs 板ID
 * @param subjects スレッド一覧
 * @param settings 板設定
 * @param query スレッドの検索語
 * @param sort 並び順（new、speed、res）
 * @param time 投稿フォームに埋め込む現在時刻（秒）
 * @param imgurClientId ImgurのクライアントID（未設定時は空文字列）
 * @param now スレッド一覧の表示に使う現在時刻（ミリ秒）
 * @param authEnabled 認証機能が有効かどうか
 * @param session ログイン中のセッション（未ログインの場合はNone）
 * @param returnPath 認証後の戻り先パス
 */
final case class BoardIndexProps(
    title: String,
    headText: String,
    bbs: BoardId,
    subjects: BbsSubjects = BbsSubjects(Nil),
    settings: Map[String, String] = Map.empty,
    query: String = "",
    sort: String = "new",
    time: String = "0",
    imgurClientId: String = "",
    now: Double = js.Date.now(),
    authEnabled: Boolean = false,
    session: Option[SessionView] = None,
    returnPath: String = "/"
)

/** 板top画面 */
object BoardIndexView {

  /**
   * 板top画面の描画コンポーネント
   *
   * 板の案内、スレッド一覧、投稿フォームを表示
   */
  final val Component = ScalaFnComponent[BoardIndexProps] { props =>
    val details = new islands.BoardDetailsProps {
      val bbs = props.bbs.value
      val headText = props.headText
      val settingsText = props.settings.map { case (k, v) => s"$k=$v" }.mkString("\n")
      val postingForm = PostingFormComponent.islandProps(PostingFormProps(
        props.bbs,
        props.time,
        imgurClientId = props.imgurClientId,
        authEnabled = props.authEnabled,
        session = props.session,
        requiredLevel = Phoebe.required(props.settings.get("BBS_PHOEBE")),
        returnPath = props.returnPath
      ))
    }

    val list = new islands.ThreadListProps {
      val bbs = props.bbs.value
      val subjectText = props.subjects.toString
      val query = props.query
      val sort = props.sort
      val now = props.now
    }

    <.div(
      ^.className :=
        "board-ui min-h-screen bg-[#fafafa] text-sm text-[#333] wrap-anywhere [--header-height:64px] [&_summary]:cursor-pointer",
      HeaderComponent.Component(HeaderProps(props.authEnabled, props.session, props.returnPath)),
      <.div(
        ^.className := "board-layout grid p-2 grid-cols-[minmax(0,3fr)_minmax(0,1fr)] items-start max-[767px]:block",
        <.main(
          ^.className := "board-main min-w-0 pr-2 max-[767px]:pr-0",
          <.h1(^.className := "board-title my-2 text-lg font-bold", props.title),
          IslandComponents.BoardDetailsJs(details),
          <.noscript(
            ^.dangerouslySetInnerHtml :=
              "<style>.board-ui .board-panel[hidden]{display:block!important}.board-ui .board-details,.board-ui [data-board-reload]{display:none}</style>"
          ),
          <.div(
            ^.className := "toolbar flex flex-wrap gap-2 p-[13px] max-[660px]:p-[9px]",
            <.form(
              ^.className := "right-controls ml-auto flex flex-wrap items-center gap-[7px] max-[660px]:ml-0 max-[660px]:w-full",
              ^.method := "get",
              <.input(
                ^.id := "board-search",
                ^.className :=
                  "w-[220px] min-w-0 max-w-full scroll-mt-[calc(var(--header-height)+8px)] border border-[#d6dce3] bg-white px-2.5 py-1 text-base hover:border-[#b9c4d0] max-[660px]:w-full max-[660px]:flex-1",
                ^.`type` := "search",
                ^.name := "q",
                ^.defaultValue := props.query,
                ^.placeholder := "スレッドを検索",
                ^.aria.label := "スレッドを検索"
              ),
              <.select(
                ^.className :=
                  "cursor-pointer rounded-md border border-[#d6dce3] bg-white p-[7px] text-[11px] text-[#465565] hover:border-[#b9c4d0]",
                ^.name := "sort",
                ^.defaultValue := props.sort,
                ^.aria.label := "並び順",
                <.option(^.value := "new", "新着順"),
                <.option(^.value := "speed", "勢い順"),
                <.option(^.value := "res", "レス数順")
              ),
              <.button(^.className := "cursor-pointer border border-[#d6dce3] bg-white px-2.5 py-1", ^.`type` := "submit", "表示")
            )
          ),
          IslandComponents.ThreadListJs(list),
          <.div(
            ^.className := "board-admin p-3 text-right",
            <.a(
              ^.className := "text-[#06f] hover:underline",
              ^.href := s"/admin/board?bbs=${URIUtils.encodeURIComponent(props.bbs.value)}",
              "管理画面へ"
            )
          )
        ),
        RightSidebarComponent.Component(RightSidebarProps(props.bbs.value, props.headText, props.settings))
      ),
      FooterComponent.Component()
    )
  }
}
