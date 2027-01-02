package io._3ch.ch3.views.components.layout

import io._3ch.ch3.views.components.subback.BoardSettingsComponent
import io._3ch.ch3.model.entity.Thread
import io._3ch.ch3.common.components.SidebarStyles
import io._3ch.ch3.common.model.SubjectText
import io._3ch.ch3.common.util.ElapsedTime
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
      ^.className := s"${Layout.SidePanelClass} text-[#333] [&_a]:underline",
      ^.aria.label := "板の情報",
      <.div(
        ^.className := Layout.SideInnerClass,
        <.section(
          ^.className := SidebarStyles.SectionClass,
          <.h2(^.className := SidebarStyles.HeadingClass, "■ 板概要・ローカルルール"),
          <.div(^.dangerouslySetInnerHtml := props.headText)
        ),
        <.section(
          ^.className := SidebarStyles.SectionClass,
          <.h2(^.className := SidebarStyles.HeadingClass, "■ 板設定"),
          BoardSettingsComponent.content(props.bbs, props.settings)
        ),
        if props.recent.isEmpty then EmptyVdom
        else
          <.section(
            ^.className := s"${SidebarStyles.SectionClass} text-[10pt]",
            <.h2(^.className := "mb-1 text-[12px] text-[tomato]", "■ 最新スレッドたれ流し中。。。"),
            props.recent.toVdomArray { thread =>
              val url = s"/test/read.cgi/${thread.boardId.value}/${thread.threadKey.value}/"
              <.div(
                ^.key := url,
                <.a(^.href := url, s"${SubjectText.decode(thread.displayTitle.value)} (${thread.resnum})"),
                <.small(
                  ^.className := "text-[#666] [font-size:inherit]",
                  s" ${ElapsedTime.format(thread.lastPostedAt.toDouble, props.now)}"
                )
              )
            }
          )
      )
    )
  }
}
