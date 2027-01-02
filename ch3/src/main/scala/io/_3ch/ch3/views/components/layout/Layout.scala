package io._3ch.ch3.views.components.layout

import japgolly.scalajs.react.facade.React

import scala.scalajs.js

/**
  * 通常画面のレイアウト
  *
  * UTF-8 の通常画面の React シェル
  * 専ブラ向けの画面は rendering.MonazillaRenderer の担当
  */
object Layout {

  /** body のクラス */
  val BodyClass: String = "bg-[#fafafa] [font-family:ArialMT,hiragino_kaku_gothic_pron]"

  /**
    * 画面全体の枠のクラス
    *
    * リンクとボタンの既定は、各部品のクラスで上書きできるように詳細度を 0 にする
    * リンクの色は、画面の中の部品が --link で変えられる
    */
  val PageClass: String =
    """group/page min-h-dvh bg-[#f2f3f7] pl-[18px] text-[14px] [overflow-wrap:anywhere] has-[.form-fixed]:pb-[60dvh]
      | xl:has-[.site-header:not(.menu-closed)]:pl-[8.1em] [:where(&_a:link)]:text-[color:var(--link,#0187e8)]
      | [:where(&_a:visited)]:text-[color:var(--link,#609)]
      | [:where(&_button)]:cursor-pointer [:where(&_summary)]:cursor-pointer""".stripMargin.replace("\n", "")

  /** 本文の書体と文字色のクラス */
  val TextClass: String = "leading-[1.4] text-[#333] [font-family:Arial,Hiragino_Sans,Meiryo,sans-serif]"

  /** 本文と右サイドバーを並べる枠のクラス */
  val ColumnsClass: String = "grid grid-cols-[minmax(0,3fr)_minmax(0,1fr)] max-md:block"

  /** 本文のクラス */
  val MainClass: String = "min-w-0 p-2"

  /** パンくずリストの下の罫線のクラス */
  val SeparatorClass: String = "mb-1 h-px border-0 bg-[#888]"

  /** 画面の見出しのクラス */
  val TitleClass: String = "text-[18px] font-normal text-[red]"

  /** 右サイドバーのクラス */
  val SidePanelClass: String =
    """side-panel min-w-0 border-l border-[#bdbdbd] text-[.85em] break-all max-md:mt-[15px] max-md:border-t max-md:border-l-0
      | [&_a]:text-[#0187e8]""".stripMargin.replace("\n", "")

  /** 右サイドバーの中身のクラス */
  val SideInnerClass: String =
    "sticky top-0 max-h-dvh overflow-y-auto [scrollbar-width:thin] max-md:static max-md:max-h-none"

  private def clientScript(src: String): React.Element = {
    React.createElement("script", js.Dictionary("type" -> "module", "src" -> src).asInstanceOf[js.Object])
  }

  /**
    * UTF-8 の通常画面を組み立てます
    *
    * @param children body に置く子要素
    * @param title ページタイトル
    * @param clientScriptSrc クライアント JS の URL
    * @return html 要素
    */
  def render(children: js.Any, title: js.UndefOr[String], clientScriptSrc: String): React.Element = {
    val meta = React.createElement("meta", js.Dictionary("charSet" -> "UTF-8").asInstanceOf[js.Object])
    val viewport = React.createElement(
      "meta",
      js.Dictionary("name" -> "viewport", "content" -> "width=device-width, initial-scale=1.0").asInstanceOf[js.Object]
    )
    val script = clientScript(clientScriptSrc)
    val headChildren: Seq[React.Node] =
      Seq[React.Node](
        meta.asInstanceOf[React.Node],
        viewport.asInstanceOf[React.Node],
        React.createElement(
          "link",
          js.Dictionary("rel" -> "stylesheet", "href" -> "/static/assets/client.css").asInstanceOf[js.Object]
        ).asInstanceOf[React.Node],
        script.asInstanceOf[React.Node]
      ) ++
        title.toOption.map(t => React.createElement("title", new js.Object(), t).asInstanceOf[React.Node]).toList

    val head = React.createElement("head", new js.Object(), headChildren*)
    val body =
      React.createElement("body", js.Dictionary("className" -> BodyClass).asInstanceOf[js.Object], children.asInstanceOf[React.Node])
    React.createElement(
      "html",
      js.Dictionary("lang" -> "ja").asInstanceOf[js.Object],
      head.asInstanceOf[React.Node],
      body.asInstanceOf[React.Node]
    )
  }
}
