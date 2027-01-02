package io._3ch.bbsclient.islands.components.feed

import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.islands.components.thread.SubjectsHook
import io._3ch.bbsclient.model.thread.SubjectList
import io._3ch.bbsclient.storage.{BrowserStorage, SeenThreads}
import io._3ch.ch3.common.components.{BreadcrumbComponent, SearchFormComponent}
import io._3ch.ch3.common.islands.FeedProps
import io._3ch.ch3.common.model.FeedTab
import io._3ch.ch3.common.util.JstTime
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

  /** 上端のリンクのクラス */
  private val tabClass =
    """shrink-0 px-2.5 py-2 text-[#333] hover:bg-[#f0f0f0] aria-[current=page]:bg-[#ff9966] aria-[current=page]:font-bold
      | aria-[current=page]:text-white""".stripMargin.replace("\n", "")

  /** 板の案内のリンクのクラス */
  private val headLinkClass = "ml-3.5 font-bold text-[blue] underline"

  /**
    * フィードのヘッダー
    *
    * ページの最上部では白、スクロールに追尾している間は半透明の背景にする
    */
  private final val Navigation = ScalaFnComponent[Props] { props =>
    for {
      following <- useState(false)
      _ <- useEffectOnMount(CallbackTo {
        val update: js.Function1[dom.Event, Unit] = _ => following.setState(dom.window.pageYOffset > 0).runNow()
        // 再読み込みでスクロール位置が戻ったときにも合わせる
        following.setState(dom.window.pageYOffset > 0).runNow()
        dom.window.addEventListener("scroll", update)
        Callback(dom.window.removeEventListener("scroll", update))
      })
    } yield <.nav(
      ^.className := s"""feed-header sticky top-0 z-[5] flex overflow-x-auto border-b-[6px] border-[#ff9966] px-2.5 pt-2 whitespace-nowrap
          | transition-colors [scrollbar-width:thin] ${
                         if following.value then "bg-white/70 backdrop-blur-[6px]" else "bg-white"
                       }""".stripMargin.replace("\n", ""),
      ^.aria.label := "フィード",
      <.a(^.className := tabClass, ^.href := "/", "総合/トップ"),
      <.a(^.className := tabClass, ^.href := props.board, VdomAttr("aria-current") := "page", props.title)
    )
  }

  /**
    * 板の案内と新規スレッド作成フォームを描画します
    *
    * 板タイトルと取得時刻の間には、ヘッダーに板を登録するボタン（☆/★）を置く予定
    *
    * @param props フィード画面のProps
    * @param fetchedAt スレ一覧を最後に取得した時刻（Unixミリ秒）
    * @param onPosted 書き込み後の処理
    * @return 板の案内
    */
  private def head(props: Props, fetchedAt: Double, onPosted: Callback): VdomElement = <.div(
    ^.className := s"head ${ThreadFeed.CardClass} bg-[#ffc] text-black",
    <.details(
      ^.open := true,
      <.summary(
        ^.className := "bbs-title rounded-[5px] bg-[#dfd] px-1.5 py-0.5 text-[18px]",
        <.b(props.title),
        " - ",
        <.time(^.className := "text-[14px]", ^.dateTime := new js.Date(fetchedAt).toISOString(), JstTime.ctime(fetchedAt / 1000))
      ),
      BreadcrumbComponent.Component(BreadcrumbComponent.Props(props.board, props.title, "inline")),
      <.div(
        ^.className := "inline",
        <.a(^.className := headLinkClass, ^.href := s"${props.board}kako/", "↩過去ログ"),
        <.a(^.className := headLinkClass, ^.href := props.subback, "↩スレ一覧")
      ),
      <.div(^.className := "my-[1.4em]", ^.dangerouslySetInnerHtml := props.headText),
      <.div(
        ^.className := "flex flex-wrap items-center gap-x-3.5 gap-y-1.5 border-t border-[#95b795] pt-2.5",
        FeedTab.values.toVdomArray { tab =>
          <.a(
            ^.key := tab.value,
            ^.className :=
              """py-1 text-[#075c97] aria-[current=page]:border-b-2 aria-[current=page]:border-[#2d6840]
                | aria-[current=page]:font-bold aria-[current=page]:text-[#222]""".stripMargin.replace("\n", ""),
            ^.href := s"${props.board}?tab=${tab.value}&${props.terms}",
            (VdomAttr("aria-current") := "page").when(tab == props.tab),
            tab.label
          )
        },
        SearchFormComponent.Component(
          SearchFormComponent.Props(props.query, props.sort, "スレッド検索", "掲載順", SearchFormComponent.Design.Feed, Some(props.tab.value))
        )
      ),
      <.div(^.className := "mt-3 border-t border-dotted border-black", "■ 新規スレッド作成"),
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
        Navigation(props),
        <.div(
          <.main(
            ^.className := "feed flow-root min-h-dvh bg-[url(/static/ba.gif)]",
            props.titlePicture.whenDefined(src =>
              <.div(
                ^.className := "bbs-img p-[5px] text-center",
                <.img(
                  ^.className := "inline-block max-h-24 max-w-full",
                  ^.src := src,
                  ^.alt := "",
                  VdomAttr("referrerPolicy") := "no-referrer"
                )
              )
            ),
            head(props, state.now, subjects.reload),
            if state.loading || state.status.isEmpty then EmptyVdom
            else <.p(^.role := "status", ^.className := ThreadFeed.ActionClass, state.status),
            ThreadFeed.Component(feed),
            <.div(^.className := "m-[5px] bg-white p-1 text-center", <.a(^.href := s"/admin/board?bbs=${bbs.value}", "管理画面へ"))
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
