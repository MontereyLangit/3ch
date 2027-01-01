package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.common.model.{BbsSubject, BbsSubjects, BoardId, SubjectText}
import io._3ch.common.islands.ThreadListProps
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.URIUtils

/**
  * 板topのスレ一覧（subback）
  */
object ThreadListIsland {

  /**
    * スレッド一覧のIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.common.islands.ThreadListProps]("thread-list")
  @JSExportTopLevel("ThreadListJs", "island-thread-list")
  def threadList(): IslandExport[ThreadListProps] = IslandExport("ThreadListJs", ThreadListProps.fields)(render)

  /**
    * スレ一覧のProps
    *
    * @param bbs 板ID
    * @param subjectText subject.txtの内容
    * @param query 検索語
    * @param sort 並べ替え条件
    * @param now サーバー描画時刻（Unixミリ秒）
    * @param feedCount フィードで表示するレス数
    * @param imgurClientId ImgurのクライアントID
    * @param feedTab フィードの選択中のタブ
    */
  final case class Props(
      bbs: BoardId,
      subjectText: String,
      query: String,
      sort: String,
      now: Double,
      feedCount: Option[Int],
      imgurClientId: String,
      feedTab: String
  )

  /**
    * スレ一覧のPropsの変換
    */
  object Props {

    /**
      * 板IDを検証してスレ一覧のPropsを返します
      *
      * @param raw Islandに渡された値
      * @return 変換後のProps
      */
    def fromJs(raw: ThreadListProps): Option[Props] =
      BoardId.create(raw.bbs).toOption.map { bbs =>
        Props(
          bbs,
          raw.subjectText,
          raw.query,
          raw.sort,
          raw.now,
          raw.feedCount.toOption.map(_.toInt),
          raw.imgurClientId.getOrElse(""),
          raw.feedTab.getOrElse("latest")
        )
      }
  }

  /**
    * スレ一覧の表示状態
    *
    * @param subjects スレ一覧
    * @param now 現在時刻（Unixミリ秒）
    * @param loading 読込中かどうか
    * @param status 更新状況の表示文言
    * @param seen 板IDとスレキーごとの既読レス数
    */
  final case class State(subjects: BbsSubjects, now: Double, loading: Boolean, status: String, seen: Map[String, String])

  /** スレ作成をフィードに通知するイベント */
  private[islands] val FeedCreated = "3ch:feed:created"

  /** 既読レス数の保存キーの接頭辞 */
  private val SeenPrefix = "3ch:threadSeen:"

  /** スレ一覧の行のレイアウト */
  private val rowGrid =
    """grid grid-cols-[minmax(0,1fr)_110px_60px_50px_60px] items-center gap-2.5 border-b border-[#dce1e6]
      | max-[660px]:grid-cols-[minmax(0,1fr)_40px_50px] max-[660px]:gap-2 max-[660px]:px-[9px]""".stripMargin.replace("\n", "")

  private def isCommon(thread: BbsSubject): Boolean = {
    val key = thread.key.value.toString
    key.startsWith("900") || key.startsWith("924")
  }

  /**
    * スレの勢いを返します
    *
    * @param thread スレ情報
    * @param now 現在時刻（Unixミリ秒）
    * @return 1日あたりのレス数（全板共通スレは0）
    */
  private[islands] def speed(thread: BbsSubject, now: Double): Double = {
    if isCommon(thread) then 0.0
    else thread.resNum / math.max(1.0 / 24, (now / 1000 - thread.key.value) / 86400)
  }

  /**
    * 板IDとスレキーをスラッシュでつないだ文字列を返します
    *
    * @param bbs 表示中の板ID
    * @param thread スレ情報
    * @return 全板共通スレの板IDを924に統一したキー
    */
  private[islands] def rowKey(bbs: BoardId, thread: BbsSubject): String =
    s"${if isCommon(thread) then "924" else bbs.value}/${thread.key.value}"

  /**
    * スレ立て時刻を日本時間で返します
    *
    * @param thread スレ情報
    * @return yyyy/MM/dd HH:mm形式の日時
    */
  private def formatCreatedAt(thread: BbsSubject): String = {
    val d = new js.Date(thread.key.value.toDouble * 1000 + 9 * 3600 * 1000)
    def two(n: Int): String = if n < 10 then s"0$n" else n.toString
    s"${d.getUTCFullYear().toInt}/${two(d.getUTCMonth().toInt + 1)}/${two(d.getUTCDate().toInt)} ${two(d.getUTCHours().toInt)}:${two(d.getUTCMinutes().toInt)}"
  }

  private def loadSeen(bbs: BoardId, subjects: BbsSubjects): Map[String, String] = {
    subjects.value.flatMap { thread =>
      val key = rowKey(bbs, thread)
      BrowserStorage.read(s"$SeenPrefix$key").map(key -> _)
    }.toMap
  }

  private def badge(stored: Option[String], count: Int): String = {
    stored.map(s => js.Dynamic.global.Number(s).asInstanceOf[Double]).filter(n => !n.isNaN && !n.isInfinity && count > n)
      .fold("")(n => s"+${count - n}")
  }

  /** スレッド一覧の列見出し */
  private val heading: VdomElement = {
    <.div(
      ^.className := s"list-head $rowGrid px-4 py-3 text-xs",
      <.span("スレッド名"),
      <.span(^.className := "max-[660px]:hidden", "スレ立て"),
      <.span(^.className := "speed numeric text-right max-[660px]:hidden", "勢い"),
      <.span(^.className := "numeric text-right", "新着"),
      <.span(^.className := "numeric text-right", "レス")
    )
  }

  // 他のタブで変更した既読レス数を反映する
  private def withStorageChange(state: State, storageKey: String, newValue: String): State = {
    if storageKey == null then state.copy(seen = Map.empty)
    else if !storageKey.startsWith(SeenPrefix) then state
    else {
      val rowKey = storageKey.substring(SeenPrefix.length)
      state.copy(seen = if newValue == null then state.seen - rowKey else state.seen.updated(rowKey, newValue))
    }
  }

  private def row(thread: BbsSubject, props: Props, state: State, common: Boolean, markSeen: (String, Int) => Callback): VdomElement = {
    val rate = if common then "—" else f"${speed(thread, state.now)}%.1f"
    val threadBoard = if common then "924" else props.bbs.value
    val key = rowKey(props.bbs, thread)
    val newClass = if thread.key.value.toString.startsWith("924") then "new numeric cap-update text-right font-bold text-[#d00]"
    else "new numeric text-right font-bold text-black"
    <.div(
      ^.key := thread.key.value.toString,
      ^.className := s"list-row relative cursor-pointer $rowGrid px-4 py-[11px] text-[13px] hover:bg-[#fafdff]",
      VdomAttr("data-thread-key") := key,
      VdomAttr("data-res") := thread.resNum.toString,
      VdomAttr("data-common") := common.toString,
      <.div(
        <.a(
          ^.href := s"/test/read.cgi/${URIUtils.encodeURIComponent(threadBoard)}/${thread.key.value}/",
          ^.className := "thread-link text-black no-underline after:absolute after:inset-0 after:content-[''] hover:text-[#2464b5]",
          ^.onClick --> markSeen(key, thread.resNum),
          VdomAttr.Event.mouse("onAuxClick") ==>
            ((e: ReactMouseEventFromHtml) => if e.button == 1 then markSeen(key, thread.resNum) else Callback.empty),
          SubjectText.decode(thread.title.value)
        ),
        <.div(^.className := "sub hidden text-xs text-[#697785] max-[660px]:block", s"勢い $rate")
      ),
      <.span(^.className := "created tabular-nums text-[#aaa] max-[660px]:hidden", if common then "—" else formatCreatedAt(thread)),
      <.span(^.className := "speed numeric text-right tabular-nums text-[#cc3d3d] max-[660px]:hidden", s"$rate/日"),
      <.span(^.className := newClass, badge(state.seen.get(key), thread.resNum)),
      <.span(^.className := "numeric text-right tabular-nums", thread.resNum)
    )
  }

  private def subback(props: Props, state: State, markSeen: (String, Int) => Callback): VdomElement = {
    val query = props.query.toLowerCase
    val filtered = state.subjects.value.filter(t => SubjectText.decode(t.title.value).toLowerCase.contains(query))
    // おすすめは続きを読めるスレを優先。トレンドは勢い順。同順位は掲載順を保つ。
    val ranked = props.feedTab match {
      case "recommended" => filtered.sortBy { thread =>
          val previous = state.seen.get(rowKey(props.bbs, thread)).flatMap(_.toIntOption)
          if previous.exists(_ < thread.resNum) then 0 else if previous.isEmpty then 1 else 2
        }
      case "trend" => filtered.sortBy(t => -speed(t, state.now))
      case _       => filtered
    }
    val sorted = props.sort match {
      case "res"   => ranked.sortBy(t => -t.resNum)
      case "speed" => ranked.sortBy(t => -speed(t, state.now))
      case _       => ranked
    }
    if props.feedCount.isDefined then <.div(ThreadFeed.Component(ThreadFeed.Props(props, sorted, state.now, markSeen)))
    else rows(props, state, markSeen, sorted)
  }

  private def rows(props: Props, state: State, markSeen: (String, Int) => Callback, sorted: List[BbsSubject]): VdomElement = {
    val (commonThreads, threads) = sorted.partition(isCommon)
    <.div(
      ^.className := "subback old-list",
      if commonThreads.isEmpty then EmptyVdom
      else
        <.details(
          ^.className := "common-threads",
          <.summary(<.b("全板共通スレ"), <.span(s"${commonThreads.size}件")),
          heading,
          commonThreads.toVdomArray(row(_, props, state, true, markSeen))
        )
      ,
      <.div(
        ^.className := "thread-list",
        heading,
        <.div(
          ^.className := "list-row archive",
          <.a(
            ^.href := s"/${URIUtils.encodeURIComponent(props.bbs.value)}/kako/",
            "過去ログ倉庫はこちら"
          )
        ),
        <.div(^.className := "list-row", <.b("最新スレッド")),
        threads.toVdomArray(row(_, props, state, false, markSeen)),
        if threads.isEmpty then <.p(^.className := "empty-state m-2 text-xs text-[#697785]", "該当するスレッドはありません。") else EmptyVdom
      )
    )
  }

  /**
    * Shift_JISのバイト列をデコードします
    *
    * @param buffer 受信したバイト列
    * @return デコードした文字列
    */
  private[islands] def decodeShiftJis(buffer: js.Any): String = {
    val decoder = js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)("shift_jis")
    decoder.decode(buffer).asInstanceOf[String]
  }

  /** スレ一覧と板フィードの切り替え */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      state <- useState(State(BbsSubjects.create(props.subjectText), props.now, loading = false, status = "", seen = Map.empty))
      mounted <- useRef(false)
      request <- useRef(Option.empty[dom.AbortController])

      // subject.txtを再取得する
      reload = {
        state.modState(_.copy(loading = true, status = "更新中…")) >> Callback {
          request.value.foreach(_.abort())
          val controller = new dom.AbortController()
          request.value = Option(controller)
          val init = new dom.RequestInit {}
          init.cache = dom.RequestCache.`no-store`
          init.credentials = dom.RequestCredentials.`same-origin`
          init.signal = controller.signal
          Future.delegate(dom.fetch(s"/${URIUtils.encodeURIComponent(props.bbs.value)}/subject.txt", init).toFuture)
            .flatMap { r =>
              if !r.ok then Future.failed(new RuntimeException(s"HTTP ${r.status}"))
              else r.arrayBuffer().toFuture.map(decodeShiftJis)
            }
            .onComplete { result =>
              if mounted.value && !controller.signal.aborted then {
                if request.value.contains(controller) then request.value = None
                result match {
                  case scala.util.Success(text) =>
                    val subjects = BbsSubjects.create(text)
                    val seen = loadSeen(props.bbs, subjects)
                    state.modState(_.copy(subjects = subjects, now = js.Date.now(), loading = false, status = "", seen = seen)).runNow()
                  case scala.util.Failure(_) =>
                    state.modState(_.copy(loading = false, status = "更新できませんでした")).runNow()
                }
              }
            }
        }
      }

      _ <- useEffectOnMount(CallbackTo {
        if props.feedCount.isEmpty then Callback.empty
        else {
          def start(): Int = dom.window.setInterval(
            () => if request.value.isEmpty && !dom.document.hidden then reload.runNow(),
            BrowserStorage.feedSeconds * 1000
          )
          var timer = start()
          val reset: js.Function1[dom.Event, Unit] = _ => {
            dom.window.clearInterval(timer)
            timer = start()
          }
          val storage: js.Function1[dom.StorageEvent, Unit] = e =>
            if e.key == BrowserStorage.FeedSecondsKey || e.key == null then reset(e)
          dom.window.addEventListener(BrowserStorage.FeedSecondsKey, reset)
          dom.window.addEventListener("storage", storage)
          Callback {
            dom.window.clearInterval(timer)
            dom.window.removeEventListener(BrowserStorage.FeedSecondsKey, reset)
            dom.window.removeEventListener("storage", storage)
          }
        }
      })
      _ <- useEffectOnMount(CallbackTo {
        val onStorage: js.Function1[dom.StorageEvent, Unit] = event => {
          if props.feedCount.isEmpty then state.modState(withStorageChange(_, event.key, event.newValue)).runNow()
        }
        val onCreated: js.Function1[dom.Event, Unit] = _ => reload.runNow()
        mounted.value = true
        if props.feedCount.isDefined then dom.window.addEventListener(FeedCreated, onCreated)
        dom.window.addEventListener("storage", onStorage)
        val seen = loadSeen(props.bbs, state.value.subjects)
        state.modState(_.copy(seen = seen)).runNow()
        Callback {
          mounted.value = false
          dom.window.removeEventListener(FeedCreated, onCreated)
          dom.window.removeEventListener("storage", onStorage)
          request.value.foreach(_.abort())
          request.value = None
        }
      })
    } yield {

      // 既読レス数を更新してlocalStorageに保存する
      def markSeen(key: String, count: Int): Callback = {
        // 閲覧中におすすめ順を変えると、開いたカードが表示範囲外に移動してしまう。
        val update =
          if props.feedCount.isDefined then Callback.empty else state.modState(s => s.copy(seen = s.seen.updated(key, count.toString)))
        update >>
          Callback(BrowserStorage.write(s"$SeenPrefix$key", count.toString))
      }

      <.div(
        ^.id := "thread-list",
        if props.feedCount.isDefined then {
          if state.value.loading || state.value.status.isEmpty then EmptyVdom
          else <.p(^.role := "status", ^.className := "feed-action", state.value.status)
        } else
          <.div(
            ^.className := "newposts border-b-2 border-[#e0e0e0] py-0.5 text-center",
            <.button(
              ^.className :=
                """inline-flex cursor-pointer items-center gap-0.5 border-0 bg-transparent p-1 text-base text-[#0187e8]
              | hover:underline disabled:cursor-wait""".stripMargin,
              ^.`type` := "button",
              VdomAttr("data-board-reload") := "",
              ^.disabled := state.value.loading,
              ^.onClick --> reload,
              "リロード",
              <.img(
                ^.src := "/static/reload.svg",
                ^.alt := "",
                ^.className := (if state.value.loading then "inline size-4 animate-spin" else "inline size-4")
              )
            ),
            <.span(
              ^.className := "block text-xs text-[#777]",
              VdomAttr("data-board-reload-status") := "",
              VdomAttr("aria-live") := "polite",
              state.value.status
            )
          )
        ,
        subback(props, state.value, markSeen)
      )
    }
  }

  /**
    * スレ一覧を描画します
    *
    * 板IDが不正な場合は何も描画しない
    *
    * @param raw Islandに渡された値
    * @return スレ一覧の表示要素
    */
  def render(raw: ThreadListProps): VdomNode = Props.fromJs(raw).fold[VdomNode](EmptyVdom)(Component(_))
}
