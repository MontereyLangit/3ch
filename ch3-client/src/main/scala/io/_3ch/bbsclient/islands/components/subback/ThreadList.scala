package io._3ch.bbsclient.islands.components.subback

import io._3ch.bbsclient.islands.components.thread.SubjectsHook
import io._3ch.bbsclient.model.thread.SubjectList
import io._3ch.bbsclient.storage.SeenThreads
import io._3ch.common.islands.ThreadListProps
import io._3ch.common.model.{BbsSubject, BoardId, SubjectText}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.URIUtils

/**
  * スレ一覧（subback）
  */
private[islands] object ThreadList {

  /**
    * スレ一覧のProps
    *
    * @param bbs 板ID
    * @param subjectText subject.txtの内容
    * @param query 検索語
    * @param sort 並べ替え条件
    * @param now サーバー描画時刻（Unixミリ秒）
    */
  final case class Props(bbs: BoardId, subjectText: String, query: String, sort: String, now: Double)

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
      BoardId.create(raw.bbs).toOption.map(bbs => Props(bbs, raw.subjectText, raw.query, raw.sort, raw.now))
  }

  /** スレ一覧の行のレイアウト */
  private val rowGrid =
    """grid grid-cols-[minmax(0,1fr)_110px_60px_50px_60px] items-center gap-2.5 border-b border-[#dce1e6]
      | max-[660px]:grid-cols-[minmax(0,1fr)_40px_50px] max-[660px]:gap-2 max-[660px]:px-[9px]""".stripMargin.replace("\n", "")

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

  private def row(
      thread: BbsSubject,
      props: Props,
      state: SubjectsHook.State,
      common: Boolean,
      markSeen: (String, Int) => Callback
  ): VdomElement = {
    val rate = if common then "—" else f"${SubjectList.speed(thread, state.now)}%.1f"
    val threadBoard = if common then "924" else props.bbs.value
    val key = SubjectList.rowKey(props.bbs, thread)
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

  private def subback(props: Props, state: SubjectsHook.State, markSeen: (String, Int) => Callback): VdomElement = {
    val sorted = SubjectList.sort(SubjectList.search(state.subjects.value, props.query), props.sort, state.now)
    val (commonThreads, threads) = sorted.partition(SubjectList.isCommon)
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

  /** スレ一覧とリロードボタン */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      subjects <- SubjectsHook.useSubjects(props.bbs, props.subjectText, props.now)
      _ <- useEffectOnMount(CallbackTo {
        val onStorage: js.Function1[dom.StorageEvent, Unit] =
          event => subjects.modSeen(SeenThreads.updated(_, event.key, event.newValue)).runNow()
        dom.window.addEventListener("storage", onStorage)
        Callback(dom.window.removeEventListener("storage", onStorage))
      })
    } yield {
      val state = subjects.state

      // 既読レス数を更新してlocalStorageに保存する
      def markSeen(key: String, count: Int): Callback =
        subjects.modSeen(_.updated(key, count.toString)) >> Callback(SeenThreads.save(key, count))

      <.div(
        ^.id := "thread-list",
        <.div(
          ^.className := "newposts border-b-2 border-[#e0e0e0] py-0.5 text-center",
          <.button(
            ^.className :=
              """inline-flex cursor-pointer items-center gap-0.5 border-0 bg-transparent p-1 text-base text-[#0187e8]
              | hover:underline disabled:cursor-wait noscript:hidden""".stripMargin,
            ^.`type` := "button",
            VdomAttr("data-board-reload") := "",
            ^.disabled := state.loading,
            ^.onClick --> subjects.reload,
            "リロード",
            <.img(
              ^.src := "/static/reload.svg",
              ^.alt := "",
              ^.className := (if state.loading then "inline size-4 animate-spin" else "inline size-4")
            )
          ),
          <.span(
            ^.className := "block text-xs text-[#777]",
            VdomAttr("data-board-reload-status") := "",
            VdomAttr("aria-live") := "polite",
            state.status
          )
        ),
        subback(props, state, markSeen)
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
