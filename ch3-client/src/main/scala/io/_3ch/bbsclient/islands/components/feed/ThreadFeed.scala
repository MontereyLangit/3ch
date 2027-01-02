package io._3ch.bbsclient.islands.components.feed

import io._3ch.bbsclient.islands.components.layouts.LinkStyles
import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.storage.{BrowserStorage, SeenThreads}
import io._3ch.bbsclient.model.thread.{SubjectList, ThreadRows, UnreadPosts}
import io._3ch.bbsclient.islands.components.thread.PostFilterHook
import io._3ch.bbsclient.islands.components.thread.PostItem
import io._3ch.bbsclient.islands.components.thread.ViewSettingsModal
import io._3ch.bbsclient.api.DatSource
import io._3ch.ch3.common.model.{BbsSubject, BoardId, SubjectText}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom
import scala.scalajs.js

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * フィードのスレの並び
  */
private[islands] object ThreadFeed {

  /**
    * フィードのスレの並びのProps
    *
    * @param posting 返信フォームに引き継ぐ新規スレッド作成フォームのProps
    * @param postCount 1スレに表示する最新レスの件数
    * @param threads 表示順のスレ一覧
    * @param now 現在時刻（Unixミリ秒）
    */
  final case class Props(
      posting: PostingForm.Props,
      postCount: Int,
      threads: List[BbsSubject],
      now: Double
  )

  /**
    * フィードのスレ1件
    *
    * @param feed 板フィードの設定
    * @param thread スレ情報
    * @param index 0から始まる表示位置
    * @param window ウィンドウに表示するURL（開いていなければNone）
    * @param setWindow ウィンドウを開閉する処理
    * @param hide スレを非表示にする処理
    */
  private final case class Item(
      feed: Props,
      thread: BbsSubject,
      index: Int,
      window: Option[String],
      setWindow: Option[String] => Callback,
      hide: Callback
  )

  /** 板の案内とスレの枠のクラス */
  val CardClass: String = "feed-content m-2.5 scroll-mt-12 rounded-[10px] p-[5px]"

  /** フィード全体の操作と案内のクラス */
  val ActionClass: String = "feed-action mx-auto my-[5px] block bg-white p-1 text-center"

  /** お知らせのリンクのクラス */
  private val noticeClass = "block text-[#f66] no-underline hover:underline"

  /** スレの見出しと省略の案内の並びのクラス */
  private val lineClass = "flex flex-wrap items-baseline gap-x-2 gap-y-[3px]"

  /** 省略と既読の位置の案内のクラス */
  private val noteClass = "bg-[#f0f0f0] text-center text-[80%] text-[#666]"

  /** 省略の案内の中のリンクとボタンのクラス */
  private val noteLinkClass = "text-inherit underline max-md:py-1"

  /** 画面に入ったスレを既読にするまでの時間（ミリ秒）。読み込みの途中で一時的に画面に入ったスレを除く */
  private val ReadDelay = 500

  private def button(label: String, action: Callback, css: String = LinkStyles.LinkClass, description: String = "") =
    <.button(
      ^.`type` := "button",
      ^.className := css,
      ^.onClick --> action,
      (TagMod(^.aria.label := description, ^.title := description)).when(description.nonEmpty),
      label
    )

  /** スレの見出しと最新レス */
  private final val Card = ScalaFnComponent[Item] { item =>
    val posting = item.feed.posting
    val thread = item.thread
    val key = SubjectList.rowKey(posting.bbs, thread)
    val bbs = BoardId.create(key.takeWhile(_ != '/')).getOrElse(posting.bbs)
    val url = s"/test/read.cgi/$key/"
    val title = SubjectText.decode(thread.title.value)
    for {
      rows <- useState(Option.empty[ThreadRows])
      filtering <- PostFilterHook.usePostFilter
      editing <- useState(false)
      composer <- useRef[String => Callback]((_: String) => Callback.empty)
      earlier <- useState(0)
      expanded <- useState(false)
      // 表示中に既読になっても未読の範囲を変えないように、最初に読んだ値を使い続ける
      seen <- useState(Option.empty[Map[String, Int]])
      _ <- useEffectOnMount(Callback(SeenThreads.load(Seq(key)).foreach(saved => seen.setState(Some(saved)).runNow())))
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
      card <- useRefToVdom[dom.html.Element]
      isVisible <- useState(false)
      _ <- useEffectOnMount(card.get.flatMap(_.fold(CallbackTo(Callback.empty))(element => observe(element, isVisible.setState(_)))))
      // 前に読んだ位置を読み終えてから、画面に入っているレスまでを既読にする
      last = seen.value.flatMap(_ => rows.value).flatMap(_.rows.lastOption).map(_.number)
      _ <- useEffectWithDeps(last.filter(_ => isVisible.value || !isObservable)) { read =>
        CallbackTo {
          val timer = read.map { number =>
            dom.window.setTimeout(
              () => {
                SeenThreads.save(key, number)
                seen.modState(_.map(saved => Map(key -> saved.getOrElse(key, number)))).runNow()
              },
              ReadDelay
            )
          }
          Callback(timer.foreach(dom.window.clearTimeout(_)))
        }
      }
    } yield {
      val total = rows.value.flatMap(_.rows.lastOption).fold(thread.resNum)(_.number)
      val updated = rows.value.flatMap(_.rows.lastOption).flatMap(r => ThreadRows.elapsed(r.date, item.feed.now))
      val rate = (SubjectList.speed(thread, item.feed.now) * total / thread.resNum).toInt
      val reply = posting.copy(
        bbs = bbs,
        threadKey = Some(thread.key),
        commands = Nil,
        onPosted = Some(revision.modState(_ + 1)),
        composer = Some(composer),
        messageLabel = s"$title への書き込み"
      )

      val (filter, setFilter) = filtering
      def open(path: String, label: String, css: String = LinkStyles.LinkClass): VdomElement =
        <.a(
          ^.className := css,
          ^.href := path,
          ^.onClick ==> { (event: ReactMouseEvent) =>
            val modified = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
            if modified || BrowserStorage.openThreadsDirectly then Callback.empty
            else event.preventDefaultCB >> item.setWindow(Some(path))
          },
          label
        )

      val body = rows.value.zip(seen.value).fold[VdomNode](<.p("読み込み中…")) { (all, saved) =>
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

        val border = saved.get(key).filter(_ => BrowserStorage.showsUnread)
        val posts = UnreadPosts.select(visible.rows, item.feed.postCount, border, earlier.value)
        val omitted = posts.omitted
        if all.rows.isEmpty then {
          <.p("レスを取得できませんでした。", button("再読み込み", revision.modState(_ + 1)), open(url, "スレッドを開く"))
        } else {
          React.Fragment(
            posts.first.map(post).toVdomArray(identity),
            if omitted <= 0 then EmptyVdom
            else {
              <.div(
                ^.className := s"skip flex flex-wrap justify-center gap-x-2.5 $noteClass",
                <.span(s"… ${omitted}レス省略 …"),
                button("▲ 前10レス分表示", earlier.modState(_ + 10), noteLinkClass),
                open(s"$url${math.max(1, omitted - 98)}-${omitted + 1}", "↩前100レス表示", noteLinkClass),
                open(url, "↩スレッドを開く", noteLinkClass)
              )
            },
            posts.read.toVdomArray(post),
            if posts.unread.isEmpty then EmptyVdom
            else <.div(^.className := s"readline $noteClass", "ここまで読んだ"),
            posts.unread.toVdomArray(post),
            if posts.folded.isEmpty then EmptyVdom
            else if expanded.value then posts.folded.toVdomArray(post)
            else {
              <.div(
                ^.className := noteClass,
                button(s"▼ 省略された${posts.folded.size}レスを表示", expanded.setState(true), noteLinkClass)
              )
            },
            posts.tail.toVdomArray(post)
          )
        }
      }
      <.article(
        ^.className := s"thread relative $CardClass bg-[#f2f3f7]",
        <.div(
          ^.className := s"head $lineClass rounded-[5px] bg-[#dfe] px-1.5 py-0.5",
          <.h1(
            ^.className := "feed-title text-[18px] font-normal text-[red]",
            open(url, s"${item.index + 1}: $title", "thread-link text-[red] no-underline hover:underline"),
            button("×", item.hide, LinkStyles.LinkClass, "このスレを非表示")
          ),
          <.span(
            ^.className := "ml-2.5 text-[13px] text-black max-md:ml-0",
            s"(Res:$total${updated.fold("")(v => s" 最終更新:$v")} 勢い:$rate/日)"
          ),
          <.div(
            ^.className := "ml-auto max-md:basis-full max-md:text-right",
            open(url, "All"),
            open(s"${url}l50", "Last50"),
            open(s"${url}1-50", "First50")
          )
        ),
        item.window.fold[VdomNode](EmptyVdom) { path =>
          ThreadWindow.Component(ThreadWindow.Props(
            title,
            url,
            path,
            rows.value,
            reply.copy(compact = false, composer = None, messageLabel = "本文"),
            next => item.setWindow(Some(next)),
            item.setWindow(None)
          ))
        },
        if !editing.value then EmptyVdom
        else ViewSettingsModal.Component(ViewSettingsModal.Props(None, filter, setFilter, editing.setState(false))),
        body,
        PostingForm.Component(reply)
      ).withRef(card)
    }
  }

  /**
    * 要素が画面に出入りするたびに処理を呼びます
    *
    * @param target 対象の要素
    * @param onChange 画面に入っているかどうかを受け取る処理
    * @return 監視を始めて、やめる処理を返すコールバック（IntersectionObserverが使えなければ何もしない）
    */
  private def observe(target: dom.Element, onChange: Boolean => Callback): CallbackTo[Callback] = CallbackTo {
    if isObservable then {
      val observer =
        new dom.IntersectionObserver((entries, _) => entries.lastOption.foreach(entry => onChange(entry.isIntersecting).runNow()))
      observer.observe(target)
      Callback(observer.disconnect())
    } else Callback.empty
  }

  private def isObservable: Boolean = js.typeOf(js.Dynamic.global.IntersectionObserver) != "undefined"

  /**
    * 続きの読み込み用コンポーネント
    *
    * 末尾が見えたときだけ次の10件を読み込む
    * IntersectionObserverに未対応のブラウザではボタンで進める
    */
  private val More = ScalaFnComponent[Callback] { next =>
    for {
      _ <- useEffectOnMount(CallbackTo(dom.document.getElementById("feed-more")).flatMap(observe(_, next.when_(_))))
    } yield <.button(^.id := "feed-more", ^.className := ActionClass, ^.onClick --> next, "次の10スレッドを表示")
  }

  /** フィードのスレの並び */
  final val Component = ScalaFnComponent[Props] { props =>
    for {
      limit <- useState(10)
      hidden <- useState(Set.empty[String])
      // ウィンドウは1つだけ開く
      opened <- useState(Option.empty[(String, String)])
    } yield {
      val (news, regular) = props.threads.partition(_.key.value.toString.startsWith("924"))
      val visible = regular.filterNot(t => hidden.value.contains(t.key.value.toString))
      <.div(
        if news.isEmpty then EmptyVdom
        else {
          <.div(
            ^.className := s"$CardClass bg-white text-[#f66]",
            <.details(
              ^.open := true,
              <.summary("３ちゃんねるからのお知らせ"),
              news.toVdomArray { notice =>
                val id = notice.key.value.toString
                <.a(^.key := id, ^.className := noticeClass, ^.href := s"/test/read.cgi/924/$id/", SubjectText.decode(notice.title.value))
              },
              <.a(^.className := noticeClass, ^.href := "/924/", "お知らせ一覧")
            )
          )
        },
        if hidden.value.isEmpty then EmptyVdom
        else {
          <.button(
            ^.className := ActionClass,
            ^.onClick --> hidden.setState(Set.empty[String]),
            "非表示を解除"
          )
        },
        visible.take(limit.value).zipWithIndex.toVdomArray { case (thread, index) =>
          val key = thread.key.value.toString
          Card.withKey(key)(Item(
            props,
            thread,
            index,
            opened.value.collect { case (owner, path) if owner == key => path },
            path => opened.setState(path.map(key -> _)),
            hidden.modState(_ + key)
          ))
        },
        if visible.isEmpty then <.p(^.className := ActionClass, "該当するスレッドはありません。") else EmptyVdom,
        if visible.sizeIs <= limit.value then EmptyVdom
        else More.withKey(limit.value.toString)(limit.setState(limit.value + 10))
      )
    }
  }
}
