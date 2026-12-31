package io._3ch.bbsclient.islands

import io._3ch.bbsclient.account.ModalDialog
import io._3ch.common.model.{BbsSubject, SubjectText}
import io._3ch.common.model.posting.SettingNote
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** スレ一覧と検索・並べ替え・既読情報を共有する板フィード */
private[islands] object ThreadFeed {
  final case class Props(list: ThreadListIsland.Props, threads: List[BbsSubject], now: Double, seen: (String, Int) => Callback)
  private final case class Item(feed: Props, thread: BbsSubject, index: Int, hide: Callback)
  private final case class Row(number: Int, name: String, mail: String, date: String, message: String, note: String)

  // datのタグは解釈せず、名前の装飾と本文の改行だけを変換する
  private def parse(dat: String): Vector[Row] =
    dat.linesIterator.zipWithIndex.flatMap { case (line, i) =>
      val fields = line.split("<>", 5)
      Option.when(fields.length == 5) {
        val author = SubjectText.decode(fields(0).replaceAll("</?b>", ""))
        def text(value: String) = SubjectText.decode(value.replaceAll("(?i)<br */?>", "\n"))
        val (message, note) = SettingNote.split(fields(3))
        Row(i + 1, author, SubjectText.decode(fields(1)), SubjectText.decode(fields(2)), text(message), text(SettingNote.text(note)))
      }
    }.toVector

  private def post(row: Row, url: String): VdomElement =
    <.div(
      ^.className := "post",
      ^.key := row.number.toString,
      <.a(^.className := "number", ^.href := s"$url${row.number}", s"${row.number} :"),
      <.b(^.className := "name", row.name),
      if row.mail.isEmpty then EmptyVdom else <.span(^.className := "mail", s"[${row.mail}]"),
      <.span(^.className := "date", row.date),
      <.div(
        ^.className := "message",
        row.message,
        if row.note.isEmpty then EmptyVdom else React.Fragment(<.hr(), <.span(^.className := "text-[#f00]", row.note))
      )
    )

  private val Card = ScalaFnComponent[Item] { item =>
    val list = item.feed.list
    val thread = item.thread
    val key = ThreadListIsland.rowKey(list.bbs, thread)
    val url = s"/test/read.cgi/${list.bbs.value}/${thread.key.value}/"
    val title = SubjectText.decode(thread.title.value)
    val time = math.floor(list.now / 1000).toLong.toString
    val reply = PostingFormIsland.Props(list.bbs, time, Some(thread.key), list.imgurClientId, Nil, compact = true)
    val rate = ThreadListIsland.speed(thread, item.feed.now).toInt
    for {
      rows <- useState(Option.empty[Vector[Row]])
      window <- useState(Option.empty[String])
      count <- useState(list.feedCount.getOrElse(3))
      _ <- useEffectOnMount(CallbackTo {
        val request = new dom.AbortController()
        val init = new dom.RequestInit {}
        init.signal = request.signal
        val path = s"/${list.bbs.value}/dat/${thread.key.value}.dat"
        val bytes = dom.fetch(path, init).toFuture.filter(_.ok).flatMap(_.arrayBuffer().toFuture)
        bytes.map(data => parse(ThreadListIsland.decodeShiftJis(data))).onComplete { result =>
          if !request.signal.aborted then rows.setState(Some(result.getOrElse(Vector.empty[Row]))).runNow()
        }
        Callback(request.abort())
      })
    } yield {
      def open(path: String, label: String) =
        <.a(
          ^.href := path,
          ^.onClick ==> { (event: ReactMouseEvent) =>
            val modified = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
            if modified then Callback.empty else event.preventDefaultCB >> window.setState(Some(path))
          },
          label
        )

      val body = rows.value.fold[VdomNode](<.p("読み込み中…")) { all =>
        val omitted = all.size - count.value - 1
        if all.isEmpty then {
          <.a(^.href := url, "レスを取得できませんでした。スレッドを開く")
        } else {
          <.div(
            all.take(1).toVdomArray(post(_, url)),
            if omitted <= 0 then EmptyVdom
            else {
              <.div(
                ^.className := "skip",
                s"… ${omitted}レス省略 …",
                <.button(^.`type` := "button", ^.onClick --> count.modState(_ + 10), "▲ 前10レス分表示"),
                open(s"$url${math.max(1, omitted - 98)}-${omitted + 1}", "↩前100レス表示"),
                <.a(^.href := url, "↩スレッドを開く")
              )
            },
            all.drop(1).takeRight(count.value).toVdomArray(post(_, url))
          )
        }
      }
      <.article(
        ^.className := "thread feed-content",
        <.div(
          ^.className := "head",
          <.h2(
            ^.className := "feed-title",
            <.a(^.href := url, ^.onClick --> item.feed.seen(key, thread.resNum), s"${item.index + 1}: $title"),
            <.button(^.`type` := "button", ^.aria.label := "このスレを非表示", ^.onClick --> item.hide, "×")
          ),
          <.span(^.className := "stats", s"(Res:${thread.resNum} 勢い:$rate/日)"),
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

  /** 初回は10スレ分だけ取得し、追加分は利用者が開いたときに読み込む */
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
              }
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
          Card.withKey(s"$key-${props.now}")(Item(props, thread, index, hidden.modState(_ + key)))
        },
        if visible.isEmpty then <.p(^.className := "feed-action", "該当するスレッドはありません。") else EmptyVdom,
        if visible.sizeIs <= limit.value then EmptyVdom
        else {
          <.button(
            ^.className := "feed-action",
            ^.onClick --> limit.modState(_ + 10),
            "次の10スレッドを表示"
          )
        }
      )
    }
  }
}
