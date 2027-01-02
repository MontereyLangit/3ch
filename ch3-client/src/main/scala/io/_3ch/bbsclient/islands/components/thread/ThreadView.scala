package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.islands.components.layouts.LinkStyles
import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.bbsclient.model.thread.{SubjectList, ThreadRows}
import io._3ch.bbsclient.model.thread.ViewSettings
import io._3ch.bbsclient.api.DatSource
import io._3ch.bbsclient.storage.SeenThreads
import io._3ch.ch3.common.islands.ThreadViewProps
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.{Failure, Success}

/**
  * スレッド画面のレスと書き込みフォーム
  *
  * サーバーが出した範囲のレスから始め、新着と前のレスは dat から読む
  */
private[islands] object ThreadView {

  /**
    * スレッド画面のProps
    *
    * @param title スレッドタイトル
    * @param url 全レス表示のURL
    * @param rows サーバーが出したレス
    * @param follows 末尾までの表示で、新着レスを続けて出すかどうか
    * @param links レスの範囲などへのリンク（URLと文言）
    * @param form 書き込みフォームのProps
    */
  final case class Props(
      title: String,
      url: String,
      rows: ThreadRows,
      follows: Boolean,
      links: List[(String, String)],
      form: PostingForm.Props
  )

  /** 新着レスを確かめる間隔（ミリ秒） */
  private val UpdateInterval = 10000

  /** 前のレスを一度に出す件数 */
  private val PreviousCount = 100

  /**
    * 表示しているレスの状態
    *
    * @param rows 表示に使うレス
    * @param dat 取得した dat（まだ取得していなければNone）
    * @param first 表示する最初のレス番号
    * @param fresh 直前の更新で増えたレスの件数と、その最初の番号
    * @param failed 直前の取得に失敗したかどうか
    */
  private final case class State(
      rows: ThreadRows,
      dat: Option[DatSource.Dat],
      first: Int,
      fresh: Option[(Int, Int)] = None,
      failed: Boolean = false
  ) {

    /**
      * 新着レスを反映した状態を返します
      *
      * @param next 再取得したdat
      * @return 更新後の表示状態
      */
    def updated(next: DatSource.Dat): State = {
      val last = rows.rows.lastOption.fold(0)(_.number)
      val added = next.rows.rows.dropWhile(_.number <= last)
      copy(next.rows, Some(next), first, added.headOption.map(row => (added.size, row.number)).orElse(fresh), failed = false)
    }
  }

  /** 前のレスと新着レスの欄のクラス */
  private val newPostsClass = "newposts my-1 border-y border-[#aaa] p-[3px] text-center text-[16px]"

  /** 画面の下に固定した書き込み欄のクラス */
  private val fixedFormClass =
    """form-fixed fixed bottom-0 left-[18px] z-[15] max-h-[60dvh] w-[min(46em,calc(100vw-18px))] overflow-auto border border-[#888]
      | bg-[honeydew] px-2 py-1 xl:group-has-[.site-header:not(.menu-closed)]/page:left-[8.1em] [&_.posting-form]:m-0""".stripMargin.replace(
      "\n",
      ""
    )

  /** スレッド画面の描画コンポーネント */
  private[islands] final val Component = ScalaFnComponent[Props] { props =>
    val last = props.rows.rows.lastOption.fold(1)(_.number)
    for {
      state <- useState(State(props.rows, None, props.rows.rows.headOption.fold(1)(_.number)))
      settings <- useState(ViewSettings())
      filtering <- PostFilterHook.usePostFilter
      dialog <- useState(false)
      fixed <- useState(false)
      composer <- useRef[String => Callback]((_: String) => Callback.empty)
      // 取得は1件ずつ行い、投稿した後の更新が先の取得に紛れないようにする
      reading <- useRef[Future[Option[DatSource.Dat]]](Future.successful(None))
      update = Callback {
        val path = s"/${props.form.bbs.value}/dat/${props.form.threadKey.fold("")(_.value.toString)}.dat"
        reading.value = reading.value.flatMap { previous =>
          DatSource.read(path, previous).transform {
            case Success(dat) =>
              if !previous.contains(dat) then state.modState(_.updated(dat)).runNow()
              else state.modState(current => if current.failed then current.copy(failed = false) else current).runNow()
              Success(Some(dat))
            case Failure(_) =>
              state.modState(_.copy(failed = true)).runNow()
              Success(previous)
          }
        }
      }
      _ <- useEffectOnMount(Callback.lazily(settings.setState(ViewSettingsStore.load())))
      _ <- useEffectWithDeps(props.follows && settings.value.autoUpdate) { enabled =>
        CallbackTo {
          if !enabled then Callback.empty
          else {
            val updateIfVisible = () => if !dom.document.hidden then update.runNow()
            val onVisible: js.Function1[dom.Event, Unit] = _ => updateIfVisible()
            val timer = dom.window.setInterval(() => updateIfVisible(), UpdateInterval)
            dom.document.addEventListener("visibilitychange", onVisible)
            Callback {
              dom.window.clearInterval(timer)
              dom.document.removeEventListener("visibilitychange", onVisible)
            }
          }
        }
      }
      // 末尾まで表示したときだけ、ここまで読んだことにする
      _ <- useEffectWithDeps(Option.when(props.follows)(state.value.rows.rows.lastOption).flatten.map(_.number)) { read =>
        Callback {
          for {
            number <- read
            key <- props.form.threadKey
          } SeenThreads.save(SubjectList.rowKey(props.form.bbs, key), number)
        }
      }
      _ <- useEffectWithDeps(state.value.fresh.map(_._2)) { fresh =>
        Callback {
          if settings.value.autoScroll then
            fresh.flatMap(n => Option(dom.document.getElementById(n.toString))).foreach(_.scrollIntoView())
        }
      }
    } yield {
      val (filter, setFilter) = filtering
      val current = state.value
      val view = settings.value
      val visible = current.rows.filter(row => !filter.hides(row))
      // 範囲を指定した画面では、dat を読んだ後も指定した末尾までにする
      val shown = visible.filter(row => row.number >= current.first && (props.follows || row.number <= last))
      val children = if view.tree then shown.children else Map.empty[Int, Vector[ThreadRows.Row]]
      val nested = if view.hideDuplicates then children.valuesIterator.flatten.map(_.number).toSet else Set.empty[Int]
      def plainLink(path: String, label: String, css: String): VdomElement = <.a(^.className := css, ^.href := path, label)
      val context = PostItem.Context(
        props.title,
        props.url,
        visible,
        filter,
        setFilter,
        text => fixed.setState(true).when_(view.fixForm) >> composer.value(text),
        dialog.setState(true),
        plainLink,
        loadMissing = Option.when(current.dat.isEmpty)(update),
        children = children,
        nests = view.hideDuplicates,
        anchored = true
      )
      val previous = math.max(1, current.first - PreviousCount)
      val form = props.form.copy(composer = Some(composer), onPosted = Option.when(props.follows)(update))

      React.Fragment(
        if current.first <= 1 then EmptyVdom
        else
          <.div(
            ^.className := newPostsClass,
            <.a(
              ^.href := s"${props.url}$previous-${current.first - 1}",
              ^.onClick ==> { (event: ReactMouseEvent) =>
                val load = if current.dat.isEmpty then update else Callback.empty
                event.preventDefaultCB >> load >> state.modState(_.copy(first = previous))
              },
              s"▲ 前の${current.first - previous}レスを表示"
            )
          )
        ,
        <.div(
          ^.className := "thread",
          shown.rows.filterNot(row => nested.contains(row.number))
            .toVdomArray(row => PostItem.Component.withKey(row.number.toString)(PostItem.Props(context, row)))
        ),
        <.div(
          ^.className := newPostsClass,
          <.a(
            ^.href := s"${props.url}?from=$last#$last",
            ^.onClick ==> ((event: ReactMouseEvent) => if props.follows then event.preventDefaultCB >> update else Callback.empty),
            "新着レスの表示"
          ),
          <.span(
            ^.role := "status",
            if current.failed then " 更新できませんでした"
            else current.fresh.fold[VdomNode](EmptyVdom)((count, n) => React.Fragment(" ", <.a(^.href := s"#$n", s"新着${count}件 ▼")))
          ),
          " ",
          <.button(
            ^.`type` := "button",
            ^.className := s"${LinkStyles.LinkClass} noscript:hidden",
            ^.onClick --> dialog.setState(true),
            "閲覧設定"
          )
        ),
        <.nav(
          ^.className := "flex flex-wrap gap-x-3.5 gap-y-1 text-[16px]",
          props.links.toVdomArray((href, label) => <.a(^.key := label, ^.href := href, label))
        ),
        <.div(
          ^.id := "reply",
          (^.className := fixedFormClass).when(fixed.value),
          <.label(
            ^.className := "noscript:hidden",
            <.input(^.`type` := "checkbox", ^.checked := fixed.value, ^.onChange --> fixed.modState(!_)),
            " 書き込み欄の位置固定"
          ),
          PostingForm.Component(form)
        ),
        if !dialog.value then EmptyVdom
        else {
          val change = (next: ViewSettings) => Callback(ViewSettingsStore.save(next)) >> settings.setState(next)
          ViewSettingsModal.Component(ViewSettingsModal.Props(Some((view, change)), filter, setFilter, dialog.setState(false)))
        }
      )
    }
  }

  /**
    * 検証済みの props を [[Props]] へ変換して描画します
    *
    * 変換できない値なら何も描画しない
    *
    * @param raw islandのprops
    * @return スレッド画面
    */
  def render(raw: ThreadViewProps): VdomNode = PostingForm.Props.fromJs(raw.postingForm).fold[VdomNode](EmptyVdom) { form =>
    val links = raw.links.toList.map(link => (link.href, link.label))
    Component(Props(raw.title, raw.url, ThreadRows.parse(raw.dat, raw.first), raw.follows, links, form))
  }
}
