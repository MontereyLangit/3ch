package io._3ch.bbs.views

import io._3ch.bbs.views.components.subback.{PostingFormComponent, PostingFormProps}
import io._3ch.bbs.views.components.layout.{FooterComponent, HeaderComponent, RightSidebarComponent, RightSidebarProps}
import io._3ch.bbs.model.entity.{BoardMenuEntry, Thread}
import io._3ch.bbs.generated.IslandComponents
import io._3ch.common.model.{BbsSubjects, BoardId}
import io._3ch.common.islands
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js
import scala.scalajs.js.URIUtils
import scala.scalajs.js.JSConverters.*

/**
  * 板top画面のprops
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
  * @param feed スレッドフィードを表示するか
  * @param menu 左メニューに出す板
  * @param recent 右サイドバーに出す更新の新しい順のスレッド
  * @param titlePicture フィードに出す看板画像のURL
  * @param tab フィードの表示タブ（latest、recommended、trend）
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
    feed: Boolean = false,
    menu: Vector[BoardMenuEntry] = Vector.empty,
    recent: Vector[Thread] = Vector.empty,
    titlePicture: Option[String] = None,
    tab: String = "latest"
)

/**
  * 板top画面
  */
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
      val postingForm = PostingFormComponent.islandProps(PostingFormProps(props.bbs, props.time, imgurClientId = props.imgurClientId))
    }

    val list = new islands.ThreadListProps {
      val bbs = props.bbs.value
      val subjectText = props.subjects.toString
      val query = props.query
      val sort = props.sort
      val now = props.now
      val feedTab = Option.when(props.feed)(props.tab).orUndefined
      val feedCount = Option.when(props.feed) {
        props.settings.get("BBS_CONTENTS_NUMBER").flatMap(_.toIntOption).filter(n => n > 0 && n <= 100).getOrElse(3).toDouble
      }.orUndefined
      val imgurClientId = Option.when(props.feed)(props.imgurClientId).orUndefined
    }

    def inFeed(content: => TagMod): TagMod = if props.feed then content else TagMod.empty
    val board = s"/${props.bbs.value}/"
    val terms = s"q=${URIUtils.encodeURIComponent(props.query)}&sort=${URIUtils.encodeURIComponent(props.sort)}"
    val filtered = props.query.nonEmpty || props.sort != "new"
    val threadList = if filtered then s"$board?$terms" else board
    val feed = if filtered then s"$board?type=feed&$terms" else s"$board?type=feed"
    def feedTab(tab: String, label: String): VdomElement =
      <.a(
        ^.href := s"$board?type=feed&tab=$tab&$terms",
        if props.tab == tab then VdomAttr("aria-current") := "page" else TagMod.empty,
        label
      )
    val search = <.form(
      ^.className := "search-input",
      ^.method := "get",
      inFeed(<.input(^.`type` := "hidden", ^.name := "type", ^.value := "feed")),
      inFeed(<.input(^.`type` := "hidden", ^.name := "tab", ^.value := props.tab)),
      <.input(
        ^.id := "board-search",
        ^.`type` := "search",
        ^.name := "q",
        ^.defaultValue := props.query,
        ^.placeholder := (if props.feed then "スレッド検索" else "キーワードを入力"),
        ^.aria.label := "スレッドを検索"
      ),
      <.button(^.`type` := "submit", <.img(^.src := "/static/magni.png", ^.alt := ""), "検索"),
      <.select(
        ^.name := "sort",
        ^.defaultValue := props.sort,
        ^.aria.label := "並び順",
        <.option(^.value := "new", if props.feed then "掲載順" else "新着順"),
        <.option(^.value := "speed", "勢い順"),
        <.option(^.value := "res", "レス数順")
      )
    )
    val crumbs = <.nav(
      ^.className := "topmenu",
      <.a(^.href := "/", "３ちゃんねる"),
      "＞",
      <.a(^.href := "/bbsmenu.html", "BBS"),
      "＞",
      <.a(^.href := board, props.title)
    )
    val intro = if props.feed then
      <.div(
        ^.className := "head feed-content",
        <.details(
          ^.open := true,
          <.summary(^.className := "bbs-title", props.title),
          crumbs,
          <.div(^.className := "head-link", <.a(^.href := s"${board}kako/", "↩過去ログ"), <.a(^.href := threadList, "↩スレ一覧")),
          <.div(^.className := "description", ^.dangerouslySetInnerHtml := props.headText),
          <.div(
            ^.className := "tools",
            feedTab("latest", "最新スレッド"),
            feedTab("recommended", "おすすめ"),
            feedTab("trend", "トレンド"),
            search
          ),
          <.div(^.className := "new-topic", "■ 新規スレッド作成"),
          PostingFormComponent.Component(PostingFormProps(props.bbs, props.time, imgurClientId = props.imgurClientId, compact = true))
        )
      )
    else
      <.div(
        crumbs,
        <.hr(^.className := "topmenu-sep"),
        <.h1(^.className := "board-title", props.title),
        IslandComponents.BoardDetailsJs(details),
        <.noscript(
          ^.dangerouslySetInnerHtml :=
            "<style>.board-ui .board-panel[hidden]{display:block!important;position:static}.board-ui .modal-head button,.board-ui .board-details button,.board-ui [data-board-reload]{display:none}</style>"
        ),
        <.div(^.className := "toolbar", search)
      )

    <.div(
      ^.className := (if props.feed then "board-ui public-ui feed-page" else "board-ui public-ui board-page"),
      HeaderComponent.Component(props.menu),
      inFeed(
        <.nav(
          ^.className := "feed-header",
          ^.aria.label := "フィード",
          <.a(^.href := "/", "総合/トップ"),
          <.a(^.href := "?type=feed&sort=new", "新"),
          <.a(^.href := "/bbsmenu.html", "板一覧"),
          <.a(^.href := threadList, "スレ一覧"),
          <.a(^.href := s"$board?type=feed", VdomAttr("aria-current") := "page", props.title)
        )
      ),
      <.div(
        ^.className := "board-layout",
        <.main(
          ^.className := (if props.feed then "board-main feed" else "board-main"),
          inFeed(props.titlePicture.whenDefined(src =>
            <.div(^.className := "bbs-img", <.img(^.src := src, ^.alt := "", VdomAttr("referrerPolicy") := "no-referrer"))
          )),
          intro,
          IslandComponents.ThreadListJs(list),
          <.div(
            ^.className := "board-admin",
            <.a(
              ^.href := s"/admin/board?bbs=${URIUtils.encodeURIComponent(props.bbs.value)}",
              "管理画面へ"
            )
          )
        ),
        if props.feed then EmptyVdom
        else RightSidebarComponent.Component(RightSidebarProps(props.bbs.value, props.headText, props.settings, props.recent, props.now))
      ),
      FooterComponent.Component()
    )
  }
}
