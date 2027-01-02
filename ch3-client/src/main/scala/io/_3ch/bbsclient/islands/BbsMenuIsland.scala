package io._3ch.bbsclient.islands

import io._3ch.bbsclient.api.MenuApi
import hx4s.annotation.islands
import hx4s.react.IslandExport
import scala.scalajs.js.annotation.JSExportTopLevel
import io._3ch.ch3.common.components.SidebarStyles
import io._3ch.ch3.common.islands.{BbsMenuFrame, BbsMenuProps}
import io._3ch.ch3.common.model.{MenuThread, MenuThreads}
import io._3ch.ch3.common.util.ElapsedTime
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
    * 板メニューのIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.BbsMenuProps]("bbs-menu")
  @JSExportTopLevel("BbsMenuJs", "island-bbs-menu")
  def bbsMenu(): IslandExport[BbsMenuProps] = IslandExport("BbsMenuJs", BbsMenuProps.fields)(render)

  private def section(title: String, threads: List[MenuThread])(note: MenuThread => String): VdomNode =
    if (threads.isEmpty) EmptyVdom
    else <.section(
      ^.className := SidebarStyles.SectionClass,
      <.h2(^.className := SidebarStyles.HeadingClass, s"■ $title"),
      threads.toVdomArray { thread =>
        <.a(
          ^.key := thread.url,
          ^.className := "my-[5px] block",
          ^.href := thread.url,
          s"${thread.title} (${thread.count})",
          <.small(^.className := "text-[#666]", note(thread))
        )
      }
    )

  /**
    * 右サイドバーのスレッド一覧
    *
    * 取得中と取得失敗時は非表示
    */
  private val ThreadSidebar = ScalaFnComponent[Unit] { _ =>
    for {
      threads <- useState(Option.empty[MenuThreads])
      _ <- useEffectOnMount(CallbackTo {
        val request = new dom.AbortController()
        MenuApi.fetchThreads(request.signal).foreach(found => if (!request.signal.aborted) threads.setState(found).runNow())
        Callback(request.abort())
      })
    } yield threads.value.fold[VdomNode](EmptyVdom) { found =>
      val now = js.Date.now()
      <.div(
        section("トレンド（勢い）", found.trending)(_ => ""),
        section("最新スレッドたれ流し中。。。", found.recent)(thread => s" ${ElapsedTime.format(thread.postedAt, now)}")
      )
    }
  }

  /** 板一覧のパンくずリスト */
  private val breadcrumbs = VdomArray(
    <.a(^.key := "top", ^.href := "/", "３ちゃんねる"),
    "＞",
    <.a(^.key := "menu", ^.href := "/bbsmenu.html", "BBS")
  )

  private def frame(id: String)(content: VdomNode): VdomNode =
    Option(dom.document.getElementById(id)).fold[VdomNode](EmptyVdom)(ReactPortal(content, _))

  /** マウント後に表示する共通メニューと板一覧の周辺要素 */
  final val Component = ScalaFnComponent[BbsMenuProps] { props =>
    for {
      mounted <- useState(false)
      _ <- useEffectOnMount(mounted.setState(true))
    } yield
      if (!mounted.value) EmptyVdom
      else React.Fragment(
        SiteHeaderIsland.Component(props.header),
        frame(BbsMenuFrame.Path)(breadcrumbs),
        frame(BbsMenuFrame.Side)(ThreadSidebar()),
        frame(BbsMenuFrame.Footer)(<.div(^.dangerouslySetInnerHtml := props.footerHtml))
      )
  }

  /**
    * 板一覧の周辺要素を描画します
    *
    * @param raw 検証済みのprops
    * @return 板一覧の周辺要素
    */
  def render(raw: BbsMenuProps): VdomNode = Component(raw)
}
