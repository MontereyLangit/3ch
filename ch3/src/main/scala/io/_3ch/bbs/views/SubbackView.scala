package io._3ch.bbs.views

import io._3ch.bbs.generated.IslandComponents
import io._3ch.bbs.model.entity.{BoardMenuEntry, Thread}
import io._3ch.bbs.views.components.layout.{FooterComponent, HeaderComponent, RightSidebarComponent, RightSidebarProps}
import io._3ch.bbs.views.components.subback.{PostingFormComponent, PostingFormProps}
import io._3ch.common.components.{BreadcrumbComponent, SearchFormComponent}
import io._3ch.common.islands
import io._3ch.common.model.{BbsSubjects, BoardId}
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * スレッド一覧画面のprops
  *
  * @param title 板の表示名
  * @param headText head.txt
  * @param bbs 板ID
  * @param subjects スレッド一覧
  * @param settings 板設定
  * @param query スレッドの検索語
  * @param sort 並び順（new、speed、res）
  * @param time 投稿フォームに埋め込む現在時刻（秒）
  * @param imgurClientId ImgurのクライアントID（設定時のみ）
  * @param now スレッド一覧の表示に使う現在時刻（ミリ秒）
  * @param menu 左メニューに出す板
  * @param recent 右サイドバーに出す更新の新しい順のスレッド
  */
final case class SubbackProps(
    title: String,
    headText: String,
    bbs: BoardId,
    subjects: BbsSubjects,
    settings: Map[String, String],
    query: String,
    sort: String,
    time: String,
    imgurClientId: String,
    now: Double,
    menu: Vector[BoardMenuEntry],
    recent: Vector[Thread]
)

/**
  * スレッド一覧画面
  */
object SubbackView {

  /**
    * スレッド一覧画面の描画コンポーネント
    *
    * 板の案内、スレッド一覧、投稿フォームを表示
    */
  final val Component = ScalaFnComponent[SubbackProps] { props =>
    val details = new islands.BoardDetailsProps {
      val bbs = props.bbs.value
      val headText = props.headText
      val settingsText = props.settings.map { case (k, v) => s"$k=$v" }.mkString("\n")
      val postingForm = PostingFormComponent.islandProps(PostingFormProps(props.bbs, props.time, imgurClientId = props.imgurClientId))
    }
    val list = new islands.ThreadListProps {
      val bbs = props.bbs.value
      val subjectText = props.subjects.toString
      val query = props.query
      val sort = props.sort
      val now = props.now
    }
    <.div(
      ^.className := "board-ui public-ui board-page",
      HeaderComponent.Component(props.menu),
      <.div(
        ^.className := "board-layout",
        <.main(
          ^.className := "board-main",
          BreadcrumbComponent.Component(BreadcrumbComponent.Props(s"/${props.bbs.value}/", props.title)),
          <.hr(^.className := "topmenu-sep"),
          <.h1(^.className := "board-title", props.title),
          IslandComponents.BoardDetailsJs(details),
          <.noscript(
            ^.dangerouslySetInnerHtml :=
              "<style>.board-ui .board-panel[hidden]{display:block!important;position:static}.board-ui .modal-head button,.board-ui .board-details button,.board-ui [data-board-reload]{display:none}</style>"
          ),
          <.div(
            ^.className := "toolbar",
            SearchFormComponent.Component(SearchFormComponent.Props(props.query, props.sort, "キーワードを入力", "新着順"))
          ),
          IslandComponents.ThreadListJs(list),
          <.div(^.className := "board-admin", <.a(^.href := s"/admin/board?bbs=${props.bbs.value}", "管理画面へ"))
        ),
        RightSidebarComponent.Component(RightSidebarProps(props.bbs.value, props.headText, props.settings, props.recent, props.now))
      ),
      FooterComponent.Component()
    )
  }
}
