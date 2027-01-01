package io._3ch.bbsclient.islands.components.feed

import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.storage.BrowserStorage
import io._3ch.bbsclient.islands.components.layouts.RModal
import io._3ch.bbsclient.model.thread.ThreadRows
import io._3ch.bbsclient.islands.components.thread.PostFilterHook
import io._3ch.bbsclient.islands.components.thread.PostItem
import io._3ch.bbsclient.islands.components.thread.ViewSettingsModal
import io._3ch.bbsclient.api.DatSource
import io._3ch.common.model.{BbsSubject, BoardId, SubjectText}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom
import scala.scalajs.js

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * スレ一覧と検索・並べ替え・既読情報を共有する板フィード
  */
private[islands] object ThreadFeed {

  /**
    * 板フィードのProps
    *
    * @param list 板のスレ一覧の設定
    * @param threads 表示順のスレ一覧
    * @param now 現在時刻（Unixミリ秒）
    * @param seen 既読レス数を保存する処理
    */
  final case class Props(list: ThreadList.Props, threads: List[BbsSubject], now: Double, seen: (String, Int) => Callback)

  /**
    * フィードのスレ1件
    *
    * @param feed 板フィードの設定
    * @param thread スレ情報
    * @param index 0から始まる表示位置
    * @param hide スレを非表示にする処理
    */
  private final case class Item(feed: Props, thread: BbsSubject, index: Int, hide: Callback)

  private def button(label: String, action: Callback, css: String = "link", description: String = "") =
    <.button(
      ^.`type` := "button",
      ^.className := css,
      ^.onClick --> action,
      (TagMod(^.aria.label := description, ^.title := description)).when(description.nonEmpty),
      label
    )

  /** スレの見出しと最新レス */
  private final val Card = ScalaFnComponent[Item] { item =>
    val list = item.feed.list
    val thread = item.thread
    val key = ThreadList.rowKey(list.bbs, thread)
    val bbs = BoardId.create(key.takeWhile(_ != '/')).getOrElse(list.bbs)
    val url = s"/test/read.cgi/$key/"
    val title = SubjectText.decode(thread.title.value)
    val time = math.floor(list.now / 1000).toLong.toString
    for {
      rows <- useState(Option.empty[ThreadRows])
      window <- useState(Option.empty[String])
      filtering <- PostFilterHook.usePostFilter
      editing <- useState(false)
      composer <- useRef[String => Callback]((_: String) => Callback.empty)
      count <- useState(list.feedCount.getOrElse(3))
      revision <- useState(0)
      _ <- useEffectWithDeps((revision.value, thread.resNum)) { _ =>
        CallbackTo {
          val request = new dom.AbortController()
          DatSource.read(s"/${bbs.value}/dat/${thread.key.value}.dat", None, request.signal).onComplete { result =>
            // 更新に失敗しても、表示中のレスは残す
            if !request.signal.aborted then
              rows.modState(current => result.toOption.map(_.rows).orElse(current).orElse(Some(new ThreadRows(Vector.empty)))).runNow()
          }
          Callback(request.abort())
        }
      }
    } yield {
      val total = rows.value.flatMap(_.rows.lastOption).fold(thread.resNum)(_.number)
      val updated = rows.value.flatMap(_.rows.lastOption).flatMap(r => ThreadRows.elapsed(r.date, item.feed.now))
      val rate = (ThreadList.speed(thread, item.feed.now) * total / thread.resNum).toInt
      val reply = PostingForm.Props(
        bbs,
        time,
        Some(thread.key),
        list.imgurClientId,
        Nil,
        compact = true,
        onPosted = Some(revision.modState(_ + 1)),
        composer = Some(composer),
        messageLabel = s"$title への書き込み"
      )

      val (filter, setFilter) = filtering
      def open(path: String, label: String, css: String = "link"): VdomElement =
        <.a(
          ^.className := css,
          ^.href := path,
          ^.onClick ==> { (event: ReactMouseEvent) =>
            val modified = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
            val navigation = if modified || BrowserStorage.openThreadsDirectly then Callback.empty
            else event.preventDefaultCB >> window.setState(Some(path))
            navigation >> item.feed.seen(key, total)
          },
          label
        )

      val body = rows.value.fold[VdomNode](<.p("読み込み中…")) { all =>
        val visible = all.filter(row => !filter.hides(row))
        val context = PostItem.Context(
          title,
          url,
          visible,
          filter,
          setFilter,
          text => composer.value(text),
          editing.setState(true),
          open
        )
        def post(row: ThreadRows.Row): VdomElement = PostItem.Component.withKey(row.number.toString)(PostItem.Props(context, row))

        val omitted = visible.rows.size - count.value - 1
        if all.rows.isEmpty then {
          <.p("レスを取得できませんでした。", button("再読み込み", revision.modState(_ + 1)), open(url, "スレッドを開く"))
        } else {
          React.Fragment(
            visible.rows.take(1).toVdomArray(post),
            if omitted <= 0 then EmptyVdom
            else {
              <.div(
                ^.className := "skip",
                <.span(s"… ${omitted}レス省略 …"),
                button("▲ 前10レス分表示", count.modState(_ + 10), "link prev"),
                open(s"$url${math.max(1, omitted - 98)}-${omitted + 1}", "↩前100レス表示"),
                open(url, "↩スレッドを開く")
              )
            },
            visible.rows.drop(1).takeRight(count.value).toVdomArray(post)
          )
        }
      }
      <.article(
        ^.className := "thread feed-content",
        <.div(
          ^.className := "head",
          <.h1(
            ^.className := "title feed-title",
            open(url, s"${item.index + 1}: $title", "thread-link"),
            button("×", item.hide, "link hide", "このスレを非表示")
          ),
          <.span(^.className := "stats", s"(Res:$total${updated.fold("")(v => s" 最終更新:$v")} 勢い:$rate/日)"),
          <.div(
            ^.className := "ranges",
            open(url, "All"),
            open(s"${url}l50", "Last50"),
            open(s"${url}1-50", "First50")
          )
        ),
        window.value.fold[VdomNode](EmptyVdom) { path =>
          val frame = <.iframe(^.src := path, ^.title := title, ^.className := "thread-window")
          RModal.Component(RModal.Props(title, window.setState(None), frame))
        },
        if !editing.value then EmptyVdom
        else ViewSettingsModal.Component(ViewSettingsModal.Props(None, filter, setFilter, editing.setState(false))),
        body,
        PostingForm.Component(reply)
      )
    }
  }

  /**
    * 末尾が見えたときだけ次の10件を読み込む
    *
    * IntersectionObserverに未対応のブラウザではボタンで進める
    */
  /** 続きの読み込み用コンポーネント */
  private val More = ScalaFnComponent[Callback] { next =>
    for {
      _ <- useEffectOnMount(CallbackTo {
        if js.typeOf(js.Dynamic.global.IntersectionObserver) == "undefined" then Callback.empty
        else {
          val target = dom.document.getElementById("feed-more")
          val observer = new dom.IntersectionObserver((entries, observer) => {
            if entries.exists(_.isIntersecting) then {
              observer.disconnect()
              next.runNow()
            }
          })
          observer.observe(target)
          Callback(observer.disconnect())
        }
      })
    } yield <.button(^.id := "feed-more", ^.className := "feed-action", ^.onClick --> next, "次の10スレッドを表示")
  }

  /** 板フィード */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      limit <- useState(10)
      hidden <- useState(Set.empty[String])
    } yield {
      val (news, regular) = props.threads.partition(_.key.value.toString.startsWith("924"))
      val visible = regular.filterNot(t => hidden.value.contains(t.key.value.toString))
      <.div(
        if news.isEmpty then EmptyVdom
        else {
          <.div(
            ^.className := "headed feed-content",
            <.details(
              ^.open := true,
              <.summary("３ちゃんねるからのお知らせ"),
              news.toVdomArray { notice =>
                val id = notice.key.value.toString
                <.a(^.key := id, ^.href := s"/test/read.cgi/924/$id/", SubjectText.decode(notice.title.value))
              },
              <.a(^.href := "/924/", "お知らせ一覧")
            )
          )
        },
        if hidden.value.isEmpty then EmptyVdom
        else {
          <.button(
            ^.className := "feed-action",
            ^.onClick --> hidden.setState(Set.empty[String]),
            "非表示を解除"
          )
        },
        visible.take(limit.value).zipWithIndex.toVdomArray { case (thread, index) =>
          val key = thread.key.value.toString
          Card.withKey(key)(Item(props, thread, index, hidden.modState(_ + key)))
        },
        if visible.isEmpty then <.p(^.className := "feed-action", "該当するスレッドはありません。") else EmptyVdom,
        if visible.sizeIs <= limit.value then EmptyVdom
        else More.withKey(limit.value.toString)(limit.setState(limit.value + 10))
      )
    }
  }
}
