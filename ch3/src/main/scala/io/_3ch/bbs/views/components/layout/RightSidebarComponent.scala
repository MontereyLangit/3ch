package io._3ch.bbs.views.components.layout

import io._3ch.bbs.views.components.subback.BoardSettingsComponent
import io._3ch.bbs.model.entity.Thread
import io._3ch.common.model.SubjectText
import io._3ch.common.util.ElapsedTime
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

/**
  * 右サイドバーのprops
  *
  * @param bbs 板ID
  * @param headText head.txtの本文
  * @param settings 板設定
  * @param recent 更新の新しい順のスレッド（空なら欄を出さない）
  * @param now 経過時間の基準の時刻（Unixミリ秒）
  */
final case class RightSidebarProps(bbs: String, headText: String, settings: Map[String, String], recent: Vector[Thread], now: Double)

/** 共通右サイドバー。PCは右端、モバイル等は本文の下に表示 */
object RightSidebarComponent {
  final val Component = ScalaFnComponent[RightSidebarProps] { props =>
    <.aside(
      ^.className :=
        """side-panel min-w-0 self-stretch border-l border-[#bdbdbd] text-[.85em] [&_section]:min-h-[50px] [&_section]:border-b 
        | [&_section]:border-[#c8c8c8] [&_section]:px-2.5 [&_section]:py-2 [&_h2]:mb-1 [&_h2]:text-[1em] [&_h2]:font-bold max-[767px]:mt-[15px] 
        | max-[767px]:border-t max-[767px]:border-l-0""".stripMargin,
      ^.aria.label := "板の情報",
      <.div(
        ^.className :=
          """side-inner sticky top-[var(--header-height)] max-h-[calc(100dvh-var(--header-height))] overflow-y-auto 
          | [scrollbar-width:thin] transition-[top] duration-200 max-[767px]:static max-[767px]:max-h-none""".stripMargin,
        <.section(
          <.h2("■ 板概要・ローカルルール"),
          <.div(^.dangerouslySetInnerHtml := props.headText)
        ),
        <.section(<.h2("■ 板設定"), BoardSettingsComponent.content(props.bbs, props.settings)),
        if props.recent.isEmpty then EmptyVdom
        else
          <.section(
            ^.className := "headline",
            <.h2("■ 最新スレッドたれ流し中。。。"),
            props.recent.toVdomArray { thread =>
              val url = s"/test/read.cgi/${thread.boardId.value}/${thread.threadKey.value}/"
              <.div(
                ^.key := url,
                <.a(^.href := url, s"${SubjectText.decode(thread.displayTitle.value)} (${thread.resnum})"),
                <.small(s" ${ElapsedTime.format(thread.lastPostedAt.toDouble, props.now)}")
              )
            }
          )
      )
    )
  }
}
