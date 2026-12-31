package io._3ch.bbsclient.islands

import io._3ch.common.islands.{BbsMenuFrame, BbsMenuProps}
import japgolly.scalajs.react.*
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 板一覧（BBSMENU）画面のうち、専ブラ向けの一覧の外側
  *
  * 専ブラがリンクを板と取り違えないように、サーバーでは何も描画しない
  * マウント後に、左メニューと、サーバーが空のまま出した枠の中身を描画する
  */
object BbsMenuIsland {

  /**
    * 最終書き込みからの経過時間を表示用に整えます
    *
    * @param postedAt 最終書き込み時刻（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return 分・時間・日のうち、1以上になる最も大きい単位の経過時間
    */
  private[islands] def elapsed(postedAt: Double, now: Double): String = {
    val minutes = ((now - postedAt) / 60000).toInt.max(0)
    if (minutes < 60) s"${minutes}分" else if (minutes < 1440) s"${minutes / 60}時間" else s"${minutes / 1440}日"
  }

  private def section(title: String, threads: List[MenuApi.Thread])(note: MenuApi.Thread => String): VdomNode =
    if (threads.isEmpty) EmptyVdom
    else <.section(
      <.h2(s"■ $title"),
      threads.toVdomArray { thread =>
        <.a(
          ^.key := thread.url,
          ^.className := "menu-thread",
          ^.href := thread.url,
          s"${thread.title} (${thread.count})",
          <.small(note(thread))
        )
      }
    )

  /** 右サイドバーの中身。取得できるまでと、取得できないときは何も出さない */
  private val Side = ScalaFnComponent[Unit] { _ =>
    for {
      threads <- useState(Option.empty[MenuApi.Threads])
      _ <- useEffectOnMount(CallbackTo {
        val request = new dom.AbortController()
        MenuApi.threads(request.signal).foreach(found => if (!request.signal.aborted) threads.setState(found).runNow())
        Callback(request.abort())
      })
    } yield threads.value.fold[VdomNode](EmptyVdom) { found =>
      val now = js.Date.now()
      <.div(
        section("トレンド（勢い）", found.trending)(_ => ""),
        section("最新スレッド", found.recent)(thread => s" ${elapsed(thread.postedAt, now)}")
      )
    }
  }

  private val path = VdomArray(
    <.a(^.key := "top", ^.href := "/", "３ちゃんねる"),
    "＞",
    <.a(^.key := "menu", ^.href := "/bbsmenu.html", "BBS")
  )

  private def frame(id: String)(content: VdomNode): VdomNode =
    Option(dom.document.getElementById(id)).fold[VdomNode](EmptyVdom)(ReactPortal(content, _))

  final val Component = ScalaFnComponent[BbsMenuProps] { props =>
    for {
      mounted <- useState(false)
      _ <- useEffectOnMount(mounted.setState(true))
    } yield
      if (!mounted.value) EmptyVdom
      else React.Fragment(
        SiteHeaderIsland.Component(props.header),
        frame(BbsMenuFrame.Path)(path),
        frame(BbsMenuFrame.Side)(Side()),
        frame(BbsMenuFrame.Footer)(<.div(^.dangerouslySetInnerHtml := props.footerHtml))
      )
  }

  /** 検証済みのpropsで描画します */
  def render(raw: BbsMenuProps): VdomNode = Component(raw)
}
