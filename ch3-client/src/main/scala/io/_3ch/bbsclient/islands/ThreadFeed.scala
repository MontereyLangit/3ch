package io._3ch.bbsclient.islands

import io._3ch.bbsclient.account.ModalDialog
import io._3ch.bbsclient.islands.feed.FeedRows
import io._3ch.common.model.{BbsSubject, BoardId, SubjectText}
import io._3ch.common.model.posting.DatHtml
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom
import scala.scalajs.js

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** スレ一覧と検索・並べ替え・既読情報を共有する板フィード */
private[islands] object ThreadFeed {
  final case class Props(list: ThreadListIsland.Props, threads: List[BbsSubject], now: Double, seen: (String, Int) => Callback)
  private final case class Item(feed: Props, thread: BbsSubject, index: Int, hide: Callback, direct: Boolean)

  private enum Panel {
    case Menu, Reactions, Author, Replies
    case Reference(number: Int)
  }

  private def button(label: String, action: Callback, css: String = "link", description: String = "") =
    <.button(
      ^.`type` := "button",
      ^.className := css,
      ^.onClick --> action,
      (TagMod(^.aria.label := description, ^.title := description)).when(description.nonEmpty),
      label
    )

  private final val Card = ScalaFnComponent[Item] { item =>
    val list = item.feed.list
    val thread = item.thread
    val key = ThreadListIsland.rowKey(list.bbs, thread)
    val bbs = BoardId.create(key.takeWhile(_ != '/')).getOrElse(list.bbs)
    val url = s"/test/read.cgi/$key/"
    val title = SubjectText.decode(thread.title.value)
    val time = math.floor(list.now / 1000).toLong.toString
    for {
      rows <- useState(Option.empty[FeedRows])
      window <- useState(Option.empty[String])
      panel <- useState(Option.empty[(Int, Panel)])
      insertion <- useState((0, ""))
      count <- useState(list.feedCount.getOrElse(3))
      revision <- useState(0)
      _ <- useEffectWithDeps(revision.value) { _ =>
        CallbackTo {
          val request = new dom.AbortController()
          val init = new dom.RequestInit {}
          init.signal = request.signal
          init.cache = dom.RequestCache.`no-store`
          val path = s"/${bbs.value}/dat/${thread.key.value}.dat"
          val bytes = dom.fetch(path, init).toFuture.filter(_.ok).flatMap(_.arrayBuffer().toFuture)
          bytes.map(data => FeedRows.parse(ThreadListIsland.decodeShiftJis(data))).onComplete { result =>
            if !request.signal.aborted then rows.setState(Some(result.getOrElse(new FeedRows(Vector.empty)))).runNow()
          }
          Callback(request.abort())
        }
      }
    } yield {
      val total = rows.value.flatMap(_.rows.lastOption).fold(thread.resNum)(_.number)
      val updated = rows.value.flatMap(_.rows.lastOption).flatMap(r => FeedRows.elapsed(r.date, item.feed.now))
      val rate = (ThreadListIsland.speed(thread, item.feed.now) * total / thread.resNum).toInt
      val reply = PostingFormIsland.Props(
        bbs,
        time,
        Some(thread.key),
        list.imgurClientId,
        Nil,
        compact = true,
        onPosted = Some(revision.modState(_ + 1)),
        insertion = insertion.value,
        messageLabel = s"$title への書き込み"
      )

      def open(path: String, label: String, css: String = "link") =
        <.a(
          ^.className := css,
          ^.href := path,
          ^.onClick ==> { (event: ReactMouseEvent) =>
            val modified = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
            val navigation = if modified || item.direct then Callback.empty
            else event.preventDefaultCB >> window.setState(Some(path))
            navigation >> item.feed.seen(key, total)
          },
          label
        )

      val body = rows.value.fold[VdomNode](<.p("読み込み中…")) { all =>
        def post(row: FeedRows.Row, nested: Boolean): VdomElement = {
          val number = row.number
          val path = s"$url$number"
          val replies = all.replies.getOrElse(number, Vector.empty)
          val author = all.byId.getOrElse(row.id, Vector.empty)
          def toggle(target: Panel): Callback = panel.modState { current =>
            if current.contains((number, target)) then None else Some((number, target))
          }
          def compose(text: String): Callback =
            insertion.modState(old => (old._1 + 1, s">>$number\n$text")) >> panel.setState(None)

          def tree(matches: Vector[FeedRows.Row]) = <.div(^.className := "treeView", matches.toVdomArray(post(_, true)))
          def html(value: String): TagMod = ^.dangerouslySetInnerHtml := DatHtml.render(value, url)
          val expanded = if nested then None else panel.value.collect { case (`number`, target) => target }
          <.div(
            ^.className := "post",
            ^.key := number.toString,
            VdomAttr("data-id") := number.toString,
            if nested then open(path, s"$number :", "number") else button(s"$number :", toggle(Panel.Menu), "link number"),
            <.div(^.className := "name", html(s"<b>${row.name}</b>")),
            if row.mail.isEmpty then EmptyVdom else <.div(^.className := "mail", s"[${row.mail}]"),
            <.div(
              ^.className := "date",
              <.span(html(row.date)),
              if row.id.isEmpty then EmptyVdom
              else if nested then <.span(" ", row.id)
              else <.span(^.className := "ids", " ", button(s"${row.id}(${author.size})", toggle(Panel.Author), "link id"))
            ),
            if expanded.contains(Panel.Menu) then
              <.div(^.className := "menu", open(path, "このレスを開く"), <.a(^.href := path, ^.target := "_blank", ^.rel := "noopener", "別タブで開く"))
            else EmptyVdom,
            <.div(
              ^.className := "message",
              ^.onClick ==> { (event: ReactMouseEvent) =>
                val target = Option(event.target).collect { case element: dom.html.Element => element }
                  .flatMap(el => Option(el.getAttribute("href"))).filter(_.startsWith(url + "#"))
                  .flatMap(_.drop(url.length + 1).toIntOption).filter(all.byNumber.contains)
                if nested || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey then Callback.empty
                else target.fold(Callback.empty)(n => event.preventDefaultCB >> toggle(Panel.Reference(n)))
              },
              html(row.message)
            ),
            if nested then EmptyVdom
            else
              <.div(
                ^.className := "post-actions",
                if replies.isEmpty then EmptyVdom else button(s"返信 ${replies.size}", toggle(Panel.Replies)),
                button("↩", compose(""), "link", "返信"),
                button("❞", compose(row.quote), "link", "引用"),
                button("＋", toggle(Panel.Reactions), "link", "リアクション"),
                button("…", toggle(Panel.Menu), "link", "レス操作")
              )
            ,
            expanded.fold[VdomNode](EmptyVdom) {
              case Panel.Menu      => EmptyVdom
              case Panel.Reactions => <.div(
                  ^.className := "menu",
                  "返信欄に追加 ",
                  List("👍", "❤️", "😂", "😮", "😢").toVdomArray(emoji =>
                    <.button(^.key := emoji, ^.`type` := "button", ^.onClick --> compose(emoji), emoji)
                  )
                )
              case Panel.Author       => tree(author)
              case Panel.Replies      => tree(replies)
              case Panel.Reference(n) => tree(all.byNumber.get(n).toList.toVector)
            }
          )
        }

        val omitted = all.rows.size - count.value - 1
        if all.rows.isEmpty then {
          <.p("レスを取得できませんでした。", button("再読み込み", revision.modState(_ + 1)), open(url, "スレッドを開く"))
        } else {
          React.Fragment(
            all.rows.take(1).toVdomArray(post(_, false)),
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
            all.rows.drop(1).takeRight(count.value).toVdomArray(post(_, false))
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
          ModalDialog.Component(ModalDialog.Props(title, window.setState(None), frame))
        },
        body,
        PostingFormIsland.Component(reply)
      )
    }
  }

  private val DirectKey = "3ch:feed:direct"

  /** 末尾が見えたときだけ次の10件を読み込む。未対応ブラウザではボタンで進める。 */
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

  final val Component = ScalaFnComponent[Props] { props =>
    for {
      limit <- useState(10)
      hidden <- useState(Set.empty[String])
      direct <- useState(false)
      _ <- useEffectOnMount(Callback {
        direct.setState(BrowserStorage.read(DirectKey).contains("1")).runNow()
      })
    } yield {
      val (news, regular) = props.threads.partition(_.key.value.toString.startsWith("924"))
      val visible = regular.filterNot(t => hidden.value.contains(t.key.value.toString))
      <.div(
        <.label(
          ^.className := "feed-preference",
          <.input(
            ^.`type` := "checkbox",
            ^.checked := direct.value,
            ^.onChange --> (Callback(BrowserStorage.write(DirectKey, if direct.value then "0" else "1")) >> direct.setState(!direct.value))
          ),
          "スレッドを直接開く"
        ),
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
          Card.withKey(s"$key-${props.now}")(Item(props, thread, index, hidden.modState(_ + key), direct.value))
        },
        if visible.isEmpty then <.p(^.className := "feed-action", "該当するスレッドはありません。") else EmptyVdom,
        if visible.sizeIs <= limit.value then EmptyVdom
        else More.withKey(limit.value.toString)(limit.setState(limit.value + 10))
      )
    }
  }
}
