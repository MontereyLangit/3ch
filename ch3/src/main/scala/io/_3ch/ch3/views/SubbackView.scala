package io._3ch.ch3.views

import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.model.entity.{BoardMenuEntry, Thread}
import io._3ch.ch3.views.components.layout.{FooterComponent, HeaderComponent, Layout, RightSidebarComponent, RightSidebarProps}
import io._3ch.ch3.views.components.subback.{PostingFormComponent, PostingFormProps}
import io._3ch.ch3.common.components.{BreadcrumbComponent, SearchFormComponent}
import io._3ch.ch3.common.islands
import io._3ch.ch3.common.model.{BbsSubjects, BoardId}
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
    val form = PostingFormProps(props.bbs, props.time, imgurClientId = props.imgurClientId)
    val details = new islands.BoardDetailsProps {
      val bbs = props.bbs.value
      val headText = props.headText
      val settingsText = props.settings.map { case (k, v) => s"$k=$v" }.mkString("\n")
      val postingForm = PostingFormComponent.islandProps(form)
    }
    val list = new islands.ThreadListProps {
      val bbs = props.bbs.value
      val subjectText = props.subjects.toString
      val query = props.query
      val sort = props.sort
      val now = props.now
    }
    <.div(
      ^.className := s"board-page ${Layout.PageClass} leading-[normal] text-[#606d90] [font-family:initial]",
      HeaderComponent.Component(props.menu),
      <.div(
        ^.className := Layout.ColumnsClass,
        <.main(
          ^.className := Layout.MainClass,
          BreadcrumbComponent.Component(BreadcrumbComponent.Props(s"/${props.bbs.value}/", props.title, "text-[16px] [&_a]:underline")),
          <.hr(^.className := Layout.SeparatorClass),
          <.h1(^.className := "text-[18px] text-black", props.title),
          IslandComponents.BoardDetailsJs(details),
          // モーダルを開けない環境では、新規スレッド作成のフォームをそのまま出す
          <.noscript(<.h2("■ 新規スレッド作成"), PostingFormComponent.Component(form)),
          <.div(
            ^.className := "mt-3 mb-[22px] flex flex-wrap items-center gap-1.5",
            SearchFormComponent.Component(
              SearchFormComponent.Props(props.query, props.sort, "キーワードを入力", "新着順", SearchFormComponent.Design.Subback)
            )
          ),
          IslandComponents.ThreadListJs(list),
          <.div(^.className := "px-2 py-3 text-right text-[12px]", <.a(^.href := s"/admin/board?bbs=${props.bbs.value}", "管理画面へ"))
        ),
        RightSidebarComponent.Component(RightSidebarProps(props.bbs.value, props.headText, props.settings, props.recent, props.now))
      ),
      FooterComponent.Component()
    )
  }
}
