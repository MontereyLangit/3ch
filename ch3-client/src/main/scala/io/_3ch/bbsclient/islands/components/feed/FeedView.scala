package io._3ch.bbsclient.islands.components.feed

import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.islands.components.thread.SubjectsHook
import io._3ch.bbsclient.model.thread.SubjectList
import io._3ch.bbsclient.storage.{BrowserStorage, SeenThreads}
import io._3ch.common.components.{BreadcrumbComponent, SearchFormComponent}
import io._3ch.common.islands.FeedProps
import io._3ch.common.model.FeedTab
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.URIUtils

/**
  * フィード画面
  */
private[islands] object FeedView {

  /**
    * フィード画面のProps
    *
    * @param title 板の表示名
    * @param headText 板概要とローカルルール
    * @param titlePicture 看板画像のURL
    * @param subjectText subject.txtの内容
    * @param query 検索語
    * @param sort 並び順（new、speed、res）
    * @param tab 選択中のタブ
    * @param now サーバー描画時刻（Unixミリ秒）
    * @param postCount 1スレッドに表示する最新レスの件数
    * @param posting 新規スレッド作成フォームのProps
    */
  final case class Props(
      title: String,
      headText: String,
      titlePicture: Option[String],
      subjectText: String,
      query: String,
      sort: String,
      tab: FeedTab,
      now: Double,
      postCount: Int,
      posting: PostingForm.Props
  ) {

    /** 板のURL */
    val board: String = s"/${posting.bbs.value}/"

    /** 引き継ぐ検索語と並び順のクエリ */
    val terms: String = s"q=${URIUtils.encodeURIComponent(query)}&sort=${URIUtils.encodeURIComponent(sort)}"

    /** スレ一覧のURL */
    val subback: String = s"${board}subback/${if query.nonEmpty || sort != "new" then s"?$terms" else ""}"
  }

  /**
    * フィード画面のPropsの変換
    */
  object Props {

    /**
      * 板IDとフォームを検証してフィード画面のPropsを返します
      *
      * @param raw Islandに渡された値
      * @return 変換後のProps（板IDが不正な場合はNone）
      */
    def fromJs(raw: FeedProps): Option[Props] = PostingForm.Props.fromJs(raw.postingForm).filter(_.bbs.value == raw.bbs).map { posting =>
      Props(
        raw.title,
        raw.headText,
        raw.titlePicture.toOption,
        raw.subjectText,
        raw.query,
        raw.sort,
        FeedTab.parse(raw.tab),
        raw.now,
        raw.postCount.toInt,
        posting.copy(compact = true)
      )
    }
  }

  private def navigation(props: Props): VdomElement = <.nav(
    ^.className := "feed-header",
    ^.aria.label := "フィード",
    <.a(^.href := "/", "総合/トップ"),
    <.a(^.href := "?sort=new", "新"),
    <.a(^.href := "/bbsmenu.html", "板一覧"),
    <.a(^.href := props.subback, "スレ一覧"),
    <.a(^.href := props.board, VdomAttr("aria-current") := "page", props.title)
  )

  private def head(props: Props, onPosted: Callback): VdomElement = <.div(
    ^.className := "head feed-content",
    <.details(
      ^.open := true,
      <.summary(^.className := "bbs-title", props.title),
      BreadcrumbComponent.Component(BreadcrumbComponent.Props(props.board, props.title)),
      <.div(
        ^.className := "head-link",
        <.a(^.href := s"${props.board}kako/", "↩過去ログ"),
        <.a(^.href := props.subback, "↩スレ一覧")
      ),
      <.div(^.className := "description", ^.dangerouslySetInnerHtml := props.headText),
      <.div(
        ^.className := "tools",
        FeedTab.values.toVdomArray { tab =>
          <.a(
            ^.key := tab.value,
            ^.href := s"${props.board}?tab=${tab.value}&${props.terms}",
            (VdomAttr("aria-current") := "page").when(tab == props.tab),
            tab.label
          )
        },
        SearchFormComponent.Component(
          SearchFormComponent.Props(props.query, props.sort, "スレッド検索", "掲載順", Some(props.tab.value))
        )
      ),
      <.div(^.className := "new-topic", "■ 新規スレッド作成"),
      PostingForm.Component(props.posting.copy(onPosted = Some(onPosted)))
    )
  )

  /** フィード画面 */
  final val Component = ScalaFnComponent[Props] { props =>
    val bbs = props.posting.bbs
    for {
      subjects <- SubjectsHook.useSubjects(bbs, props.subjectText, props.now)
      _ <- useEffectOnMount(CallbackTo {
        def start(): Int = dom.window.setInterval(
          () => if !dom.document.hidden then subjects.reloadIdle.runNow(),
          BrowserStorage.feedSeconds * 1000
        )
        var timer = start()
        val reset: js.Function1[dom.Event, Unit] = _ => {
          dom.window.clearInterval(timer)
          timer = start()
        }
        val storage: js.Function1[dom.StorageEvent, Unit] = event =>
          if event.key == BrowserStorage.FeedSecondsKey || event.key == null then reset(event)
        dom.window.addEventListener(BrowserStorage.FeedSecondsKey, reset)
        dom.window.addEventListener("storage", storage)
        Callback {
          dom.window.clearInterval(timer)
          dom.window.removeEventListener(BrowserStorage.FeedSecondsKey, reset)
          dom.window.removeEventListener("storage", storage)
        }
      })
    } yield {
      val state = subjects.state
      val ranked = SubjectList.rank(
        SubjectList.search(state.subjects.value, props.query),
        props.tab,
        state.now,
        thread => state.seen.get(SubjectList.rowKey(bbs, thread)).flatMap(_.toIntOption)
      )
      val threads = SubjectList.sort(ranked, props.sort, state.now)
      // 閲覧中におすすめ順を変えると、開いたカードが表示範囲外に移動してしまうので、保存だけする
      val feed = ThreadFeed.Props(
        props.posting,
        props.postCount,
        threads,
        state.now,
        (key, count) => Callback(SeenThreads.save(key, count))
      )
      React.Fragment(
        navigation(props),
        <.div(
          ^.className := "board-layout",
          <.main(
            ^.className := "board-main feed",
            props.titlePicture.whenDefined(src =>
              <.div(^.className := "bbs-img", <.img(^.src := src, ^.alt := "", VdomAttr("referrerPolicy") := "no-referrer"))
            ),
            head(props, subjects.reload),
            if state.loading || state.status.isEmpty then EmptyVdom
            else <.p(^.role := "status", ^.className := "feed-action", state.status),
            ThreadFeed.Component(feed),
            <.div(^.className := "board-admin", <.a(^.href := s"/admin/board?bbs=${bbs.value}", "管理画面へ"))
          )
        )
      )
    }
  }

  /**
    * フィード画面を描画します
    *
    * 板IDが不正な場合は何も描画しない
    *
    * @param raw Islandに渡された値
    * @return フィード画面
    */
  def render(raw: FeedProps): VdomNode = Props.fromJs(raw).fold[VdomNode](EmptyVdom)(Component(_))
}
